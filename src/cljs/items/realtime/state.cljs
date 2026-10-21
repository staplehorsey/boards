(ns items.realtime.state
  "Live sync with the Boards server (server mode only; docs/SERVER.md,
  \"Live sync\"). Original: items.realtime.state and the /api/events.sub
  socket (main.js:197179).

  - Out: every change to the item store (whatever made it) is compared
    with what the server last had, and changed items are written over the
    socket in batches (`{\"type\":\"write\",\"items\":[…]}`).
  - In: other clients' commits (`items` frames) merge into the store;
    objects without :gfx are rendered first. On `resync`, and whenever the
    socket (re)connects, `items.sync` fetches what changed since the last
    stag.
  - Presence: this client's pointer and selection on the open board go out
    throttled; others' land in board.multiplayer.state.
  - Rooms per board (server/src/hub.rs): the socket hears the objects of
    the boards open here (`watch!`) as they change; of another board's, only
    that they changed (`changed`): this client then reads them
    (`items.sync`) when it opens a board. The stag it reads from is the
    lowest it may lack: of the workspace's other items (`:stag`), of each
    board open (`:room-stags`), of the boards told of (`:behind`)."
  (:require [app.api :as api]
            [app.snackbar.state]
            [app.transit]
            [board.multiplayer.moves :as remote-moves]
            [board.multiplayer.smooth :as smooth]
            [board.multiplayer.strokes :as strokes]
            [board.object.state.transient :as transient]
            [board.input.state :as board-input]
            [board.multiplayer.state :as mp]
            [board.object.state.upd :as upd]
            [board.state.sync :as board-sync]
            [board.undo.track.state :as track]
            [editor.core.state.focus]
            [editor.core.views.input :as input]
            [editor.selection.dom :as selection-dom]
            [items.state :as items]
            [page.model :as page-model]
            [items.state.tree :as items.tree]
            [items.sync.diff :as diff]
            [clojure.string :as str]
            [items.sync.wire :as wire]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]
            [workspace.state.get]))

(defonce ^:private state
  (atom {:workspace-id nil
         :access :readwrite
         :socket nil
         :connection nil
         :stag 0
         ;; item-id -> the item as the server has it (or will, once sent)
         :known {}
         ;; item-id -> item waiting to be written
         :pending {}
         ;; batches written and not yet acknowledged, oldest first: [{item-id item}]
         :inflight []
         ;; item-id -> the stag our last acknowledged write of it got (at most)
         :acked {}
         ;; ids of the items the server has
         :on-server #{}
         ;; item-id -> the item as the server last told us it is (what a change to it is a diff of,
         ;; and what a remote version is compared with), and item-id -> the data last sent of it,
         ;; unacknowledged (the next diff goes from there)
         :base {}
         :sent {}
         ;; Rooms per board: board-id -> how many views have it open here
         :rooms {}
         ;; board-id -> the highest stag heard in its room (or since it was opened)
         :room-stags {}
         ;; the lowest stag of objects on boards not open here, told of and not read yet
         :behind nil
         :attempt 0}))

(defonce ^:private flush-timer (atom nil))

(defn sync-state
  "What live sync holds of item `item-id` (for tests and the fuzzer's reports): the stag of what
  it last heard, of its own last acknowledged write, and whether a change of it waits or is in flight."
  [item-id]
  (let [{:keys [known acked pending inflight base]} @state]
    {:known (:stag (get known item-id)) :acked (get acked item-id) :base (:stag (get base item-id))
     :pending (contains? pending item-id) :inflight (boolean (some #(contains? % item-id) inflight))}))

(defn open-rooms
  "The boards (and docs) whose changes this client hears as they happen: those a view has open."
  []
  (keys (:rooms @state)))

(defn saving?
  "Whether changes are waiting to be written or not yet acknowledged.
  Original: Yac (the sync indicator n3h shows it)."
  []
  (let [{:keys [pending inflight]} @state]
    (boolean (or (seq pending) (seq inflight)))))
(defn connected? [] (some-> ^js (:socket @state) .-readyState (= 1)))

;; ---------------------------------------------------------------------------
;; What the server has

(defn- remember! [items]
  (swap! state (fn [s] (-> s
                           (update :known into (map (juxt :item-id identity)) items)
                           (update :on-server into (map :item-id) items)))))

(defn- set-base!
  "These are the items as the server has them now."
  [items]
  (swap! state (fn [s] (-> s
                           (update :base into (map (juxt :item-id identity)) items)
                           (update :sent #(apply dissoc % (map :item-id items)))))))

(defn- writable? [{:keys [item-type parent-id]}]
  (and parent-id (contains? wire/writable-types item-type)))

(defn- changed-items
  "Items of `new` (an app-db) that differ from what the server has. With
  `old`, only parents whose children changed since `old` are looked at."
  [old new known]
  (let [old-roots (:items old)]
    (for [[parent-id root] (:items new)
          :let [children (get-in root [:woc :items])
                old-children (get-in old-roots [parent-id :woc :items])]
          :when (or (nil? old) (not (identical? children old-children)))
          [item-id item] children
          :when (and (not (identical? item (get old-children item-id)))
                     (writable? item)
                     (not (wire/same-content? item (get known item-id))))]
      item)))

(defn- removed-items
  "Items the server has that are gone from the store (not just moved)."
  [old new known]
  (for [[parent-id root] (:items old)
        :let [children (get-in root [:woc :items])
              new-children (get-in new [:items parent-id :woc :items])]
        :when (not (identical? children new-children))
        [item-id _] children
        :when (and (not (contains? new-children item-id))
                   (nil? (items/get-item new item-id)))
        :let [known-item (get known item-id)]
        :when (and known-item (writable? known-item) (not (:deleted known-item)))]
    (assoc known-item :deleted true)))

(declare flush!)
(declare resend-presence!)

(defn- schedule-flush! []
  (when-not @flush-timer
    (reset! flush-timer (js/setTimeout (fn [] (reset! flush-timer nil) (flush!)) 100))))

(defn- with-restore
  "`item`, marked as undeleting what the server has deleted (the last version
  the server told of is deleted, this one isn't), or as an earlier queued
  version of it was."
  [{:keys [known pending]} {:keys [item-id deleted] :as item}]
  (if (and (not deleted) (or (:deleted (get known item-id)) (:sync/restore (get pending item-id))))
    (assoc item :sync/restore true)
    item))

(defn- queue! [items]
  (when (seq items)
    (swap! state (fn [s]
                   (let [items (map #(with-restore s %) items)]
                   (-> s
                       (update :pending into (map (juxt :item-id identity)) items)
                       (update :known into (map (juxt :item-id identity)) items)))))
    (schedule-flush!)))

(defn- send! [msg]
  (when (connected?)
    (.send ^js (:socket @state) (js/JSON.stringify (clj->js msg)))
    true))

(defn- fresh
  "The item to write for what was queued: as the store has it now (a remote change may have merged
  into it since), unless it is gone."
  [item]
  (if (:deleted item)
    item
    (let [now (items/get-item @flow/app-db (:item-id item))]
      (cond-> (or now item) (and now (:sync/restore item)) (assoc :sync/restore true)))))

(defn- write-of
  "[wire-write item] for pending `item`: a diff of its data against what the server last had (and
  what was sent since) when the server has the item, else the whole item."
  [{:keys [on-server base sent acked] :as _s} item]
  (let [id (:item-id item)
        from (or (get sent id) (:data (get base id)))
        known-base (get base id)]
    (if (and (contains? wire/diffable-types (:item-type item)) (not (:deleted item))
             (contains? on-server id) known-base from)
      (let [d (diff/diff from (:data item))
            unchanged? (and (nil? d) (= (:parent-id item) (:parent-id known-base)) (= (:item-type item) (:item-type known-base))
                            (not (:deleted known-base)))]
        (when-not unchanged?
          (wire/item->diff-wire item (or d {}) (max (or (:stag known-base) 0) (get acked id 0)))))
      (wire/item->wire item))))

(defn flush!
  "Writes the pending items, if the socket is open."
  []
  (let [{:keys [pending access]} @state
        ;; A commenter writes comments only (the server refuses the rest).
        pending (if (= :comment access) (into {} (filter (comp #{:comment} :item-type val)) pending) pending)
        pending (into {} (map (fn [[id item]] [id (fresh item)])) pending)
        s @state
        writes (into {} (keep (fn [[id item]] (when-let [w (write-of s item)] [id w]))) pending)]
    (when (and (seq pending) (contains? #{:readwrite :comment} access) (connected?))
      (let [sent-items (select-keys pending (keys writes))]
        (swap! state (fn [s] (cond-> (update s :pending #(apply dissoc % (keys pending)))
                               (seq sent-items)
                               (-> (update :inflight conj sent-items)
                                   (update :sent into (map (fn [[id item]] [id (:data item)]))
                                           (filter (comp wire/diffable-types :item-type val) sent-items))))))
        (when (seq writes)
          (.send ^js (:socket @state)
                 (js/JSON.stringify #js {:type "write" :items (into-array (vals writes))})))))))


(defn- written!
  "The oldest write in flight was committed, its items at `stag` or below
  (nil: it failed)."
  [stag]
  (swap! state (fn [{:keys [inflight] :as s}]
                 (if-let [batch (first inflight)]
                   (cond-> (update s :inflight (comp vec rest))
                     (number? stag) (-> (update :acked into (map (fn [id] [id stag])) (keys batch))
                                        (update :on-server into (keys batch))
                                        ;; The server has them as sent now (and what it merged in, which it
                                        ;; tells us of): what the next change is a diff of. (Unless a newer
                                        ;; version of it came meanwhile.)
                                        (update :base (fn [base] (reduce (fn [base [id item]]
                                                                           (if (< (or (:stag (get base id)) 0) stag)
                                                                             (assoc base id (assoc item :stag stag))
                                                                             base))
                                                                         base batch)))
                                        (update :sent (fn [sent] (reduce (fn [sent [id item]]
                                                                           (if (identical? (:data item) (get sent id)) (dissoc sent id) sent))
                                                                         sent batch)))))
                   s))))

(defn- reject-new-objects!
  "The write in flight was refused for the plan's object limit: the objects
  in it that the server never had are taken back."
  []
  (let [{:keys [inflight on-server]} @state
        rejected (for [[id item] (first inflight)
                       :when (and (= :object (:item-type item)) (not (:deleted item)) (not (contains? on-server id)))]
                   id)]
    (when (seq rejected)
      (flow/dispatch ::reject-objects rejected)
      (flow/dispatch :app.snackbar.state/show-error
                     {:title "Free object limit reached" :description "Upgrade to create unlimited board objects."}))))

(defn- refused!
  "The write in flight was refused (not for the plan's limit): this browser must not keep, unseen,
  what nobody else has. The person is told, and the items in it the server has go back to its
  version of them."
  [message]
  (let [{:keys [inflight base]} @state
        known (keep (fn [[id _]] (get base id)) (first inflight))]
    (flow/dispatch :app.snackbar.state/show-error
                   {:title "Some changes could not be saved" :description (str message)})
    (when (seq known)
      (flow/dispatch ::apply-remote-items (to-array (map wire/item->wire known)) :deleted))))

(defn- requeue-inflight!
  "The socket closed with writes unacknowledged: they go out again (writes
  are idempotent upserts), under any newer local changes, as diffs of what the server last
  told us."
  []
  (swap! state (fn [{:keys [inflight pending] :as s}]
                 (assoc s :inflight [] :sent {} :pending (merge (apply merge inflight) pending)))))

(defn- watch-store!
  "Queues every local change to the item store for writing."
  []
  (add-watch flow/app-db ::sync-out
             (fn [_ _ old new]
               (when-not (identical? (:items old) (:items new))
                 (let [known (:known @state)]
                   (queue! (concat (changed-items old new known) (removed-items old new known))))))))

;; ---------------------------------------------------------------------------
;; Applying others' changes

(def ^:private container-types #{:workspace :section :trash :folder :file :multipage})

(defn- move-out
  "Takes `existing` out of its old parent when `item` moved elsewhere."
  [db existing item]
  (if (and existing (not= (:parent-id existing) (:parent-id item)))
    (-> db
        (update-in [:items (:parent-id existing) :woc :items] dissoc (:item-id item))
        (update-in (items.tree/index-path (:parent-id existing)) #(some-> % (vindex/dissoc-id (:item-id item)))))
    db))

(defn- apply-tree-item [db item]
  (let [existing (items/get-item db (:item-id item))
        db (-> (move-out db existing item)
               (cond-> (and (contains? container-types (:item-type item)) (not= :workspace (:item-type item))
                            (nil? (get-in db [:items (:item-id item) :woc])))
                 (items/init-items-parent item))
               (items/upsert-item item))]
    (try
      (-> db
          (update-in (items.tree/index-path (:parent-id item)) #(some-> % (vindex/dissoc-id (:item-id item))))
          (items.tree/index-item item))
      (catch :default e
        (js/console.warn "Could not place item" (str (:item-id item)) (str (:item-type item) " order " (pr-str (get-in item [:data :order]))) e)
        db))))

(defn- stale?
  "Whether a version is older than our last acknowledged write of the item (e.g. a sync answer that
  crossed our write), or than the one heard (what a board's room and the rest of the workspace say
  may come in another order)."
  [{:keys [item-id stag]}]
  (let [{:keys [acked known]} @state]
    (or (when-let [ours (get acked item-id)] (and (number? stag) (<= stag ours)))
        (when-let [had (:stag (get known item-id))] (and (number? stag) (number? had) (< stag had))))))

(defn- changed-here?
  "Whether the item has local changes not yet written or acknowledged."
  [item-id]
  (let [{:keys [pending inflight]} @state]
    (or (contains? pending item-id) (some #(contains? % item-id) inflight))))

(defn- merge-local
  "`remote` (an item as the server has it now) with the changes made here that it doesn't have yet:
  a block's or an object's data is the remote's with the local diff under it (items.sync.diff);
  anything else changed here keeps the local version (nil)."
  [db {:keys [item-id] :as remote}]
  (if (changed-here? item-id)
    (let [local (items/get-item db item-id)
          base (get-in @state [:base item-id])]
      (when (and local base (contains? wire/diffable-types (:item-type remote))
                 (not (:deleted remote)) (not (:deleted local)))
        (let [merged (diff/merge-remote (:data base) (:data local) (:data remote))]
          ;; An object that comes without its drawing (the server changed it: an agent moved
          ;; or retyped it) is drawn again here: a drawing of ours, made from the version
          ;; before, isn't kept over it.
          (assoc remote :data (if (and (= :object (:item-type remote)) (nil? (:gfx (:data remote))) (nil? (:rgfx (:data remote))))
                                (dissoc merged :gfx :rgfx)
                                merged)))))
    remote))

(defn- keep-selection
  "The selection of the open editor, if it is in one of the blocks `blocks` (as merged now), is put
  where its characters are now: a position is anchored to the entry it follows (its node key), so
  what others type before it doesn't move it. It waits to be placed once the text is drawn."
  [db blocks]
  (let [{:keys [object-id] :as sel} (input/selection db)
        ;; Where the selection is now: read from the editor (the DOM's, or what an edit left and the DOM
        ;; hasn't been given yet), as what the store has may be a moment behind it.
        live (let [cur @selection-dom/current]
               (when (and object-id (= object-id (:object-id cur)) (:selection cur))
                 (let [[a f] ((:selection cur))] (when (and a f) {:anchor a :focus f}))))
        waiting (when object-id (input/pending db object-id))
        {:keys [anchor focus]} (cond live live
                                     (map? waiting) waiting
                                     (vector? waiting) {:anchor waiting :focus waiting}
                                     :else sel)]
    (if-not (and object-id (flow/sub db :editor.core.state.focus/dom-focus? object-id))
      db
      (let [fix (fn [pos]
                  (let [[block-id offset] (when (vector? pos) pos)]
                    (if-let [item (some #(when (= block-id (:item-id %)) %) blocks)]
                      (if-let [old (items/get-item db block-id)]
                        [block-id (page-model/key->offset (get-in item [:data :nodes])
                                                          (page-model/offset->key (get-in old [:data :nodes]) offset))]
                        pos)
                      pos)))
            a (fix anchor) f (fix focus)]
        ;; (Drawn again, the text takes the caret off: it is placed even where it stays.)
        (if (some (fn [pos] (and (vector? pos) (some #(= (first pos) (:item-id %)) blocks))) [anchor focus])
          (input/set-pending db object-id (if (= a f) a {:anchor a :focus f}))
          db)))))

(defn- end-edit-of-deleted [db]
  (let [id (flow/sub db :board.input.state/input-object-id)
        o (when id (items/get-item db id))]
    (if (and o (:deleted o)) (board-input/unset-input-object-id db) db)))

;; ---------------------------------------------------------------------------
;; Per-item members' access (server member_access.rs): what the user may do
;; with an item and what is in it, where a setting says, instead of what their
;; role gives: {item-id "none"|"view"|"comment"|"edit"} (items.member-access-map).

(defn- access-of-words [words base]
  (let [a (case words "edit" :readwrite "comment" :comment :read)
        rank {:read 0 :comment 1 :readwrite 2}]
    (if (< (rank a) (rank base 2)) a base)))

(defn- member-access-of [m]
  (into {} (map (fn [[k v]] [(uuid (name k)) v])) m))

(defn- with-member-access
  "`items` (all of a workspace's) with the access of the nearest setting over each."
  [items]
  (let [{:keys [member-access access]} @state]
    (if (empty? member-access)
      items
      (let [by-id (into {} (map (juxt :item-id identity)) items)]
        (mapv (fn [item]
                (if (contains? container-types (:item-type item))
                  (let [words (loop [id (:item-id item) n 0]
                                (when (and id (< n 64))
                                  (or (get member-access id) (recur (:parent-id (by-id id)) (inc n)))))]
                    (cond-> item words (assoc :access (access-of-words words access))))
                  item))
              items)))))

(defn apply-member-access
  "The tree items of `db` take the access of the nearest setting up their tree,
  or the user's."
  [db]
  (let [{:keys [member-access access]} @state]
    (if (empty? member-access)
      db
      (reduce (fn [db item]
                (if (contains? container-types (:item-type item))
                  (let [words (loop [id (:item-id item) n 0]
                                (when (and id (< n 64))
                                  (or (get member-access id)
                                      (recur (:parent-id (items/get-item db id)) (inc n)))))
                        a (if words (access-of-words words access) access)]
                    (if (= a (:access item)) db (items/upsert-item db (assoc item :access a))))
                  db))
              db (items/all-items db)))))

(defn- lays-out?
  "Whether this client writes back what it laid out of board `board-id` (objects
  that came without a drawing): the one of the connections on the board (this
  one and those whose presence is heard there) that sorts first does, so the
  others, which lay them out the same, don't write them again."
  [db board-id]
  (let [me (some-> (:connection @state) str)
        others (map str (keys (get-in db [::mp/mp board-id])))]
    (or (nil? me) (every? #(neg? (compare me %)) (remove #{me} others)))))

(defn apply-remote-items
  "Merges items changed elsewhere (wire objects) into the store. `mode` :merged is what the server
  merged into our own write (not stale), :deleted what it kept deleted under our own write (the
  server's version wins over local changes)."
  [db wire-items & [mode]]
  (let [{:keys [workspace-id access]} @state
        remotes (cond->> (map #(wire/wire->item % workspace-id access) wire-items) (nil? mode) (remove stale?))
        items (if (= mode :deleted) remotes (keep #(merge-local db %) remotes))
        {objects true others false} (group-by #(= :object (:item-type %)) items)
        {blocks true others false} (group-by #(= :block (:item-type %)) others)
        {table-items true others false} (group-by #(contains? #{:tb-head :tb-row} (:item-type %)) others)
        ;; Containers first, so their children have somewhere to go.
        others (sort-by #(if (contains? container-types (:item-type %)) 0 1) others)
        db (reduce apply-tree-item db others)
        ;; The blocks of a doc come into it as they are; the caret stays on its character.
        db (keep-selection db blocks)
        db (reduce items/upsert-item db blocks)
        ;; A table's head and rows too (they aren't in the tree, nor drawn on their own);
        ;; a board's table is drawn again from them, here only (not a change to write).
        db (reduce items/upsert-item db table-items)
        redrawn (board-sync/tables-of db table-items)
        db (reduce board-sync/redraw-table db redrawn)
        db (reduce-kv (fn [db board-id objects]
                        (if (get-in db [:items board-id :woc])
                          ;; Others' moves drawn here stay drawn; objects only moved ease
                          ;; from where they were drawn into place (board.multiplayer.moves).
                          (let [before (into {} (keep (fn [{:keys [item-id]}]
                                                        (when-let [o (get-in db [::transient/objects board-id item-id])]
                                                          [item-id o])))
                                             objects)]
                            (-> (board-sync/apply-remote-objects db board-id objects)
                                (remote-moves/redraw)
                                (remote-moves/settle-changes board-id before)))
                          ;; A board this client doesn't have (yet): keep the objects.
                          (reduce items/upsert-item db objects)))
                      db (group-by :parent-id objects))]
    (remember! (keep #(items/get-item db (:item-id %)) (concat items redrawn)))
    ;; The server's versions are what the next local change is a diff against.
    (set-base! (filter (fn [r] (some #(= (:item-id r) (:item-id %)) items)) remotes))
    ;; Those an order-key collision moved (board.state.sync, items.state.tree): their new
    ;; key is written back, as the original does; so are the objects that came without a
    ;; drawing and were laid out here (board.state.sync/render-unrendered), by one of the
    ;; clients that have their board open (`lays-out?`). Not by a client that may not
    ;; write them: its own version would stay pending.
    (when-let [moved (and (= :readwrite (:access @state))
                          (seq (keep #(items/get-item db %)
                                     (concat (:sync/write-back db)
                                             (filter #(lays-out? db (:parent-id (items/get-item db %))) (:sync/relaid db))))))]
      (queue! moved))
    (when (remote-moves/busy? db) (smooth/kick!))
    (-> (dissoc db :sync/write-back :sync/relaid)
        ;; The object whose text is being edited here was deleted by someone: the edit ends with it.
        (end-edit-of-deleted)
        ;; What came in takes the access of the members' settings over it.
        (cond-> (and (seq (:member-access @state)) (seq others)) apply-member-access))))

(flow/reg-event ::apply-remote-items apply-remote-items)

(defn reject-objects
  "Takes the objects `ids` back: they are marked deleted, without a step of
  their own in the undo history."
  [db ids]
  (binding [track/*tracking?* false]
    (reduce (fn [db id]
              (if-let [object (items/get-item db id)]
                (upd/update-object db (assoc object :deleted (app.transit/now)))
                db))
            db ids)))

(flow/reg-event ::reject-objects reject-objects)

;; ---------------------------------------------------------------------------
;; The socket

(defn- note-stag! [stag]
  (when (number? stag) (swap! state update :stag max stag)))

(defn- with-snapshot
  "A first load's answer with the items of the snapshot it names (a URL a CDN
  may serve; the server serves it too) before its own (the caller's private
  sections): what the answer would have been inline. When the snapshot can't
  be had (its URL expired meanwhile, say), `inline` (the load asked again
  without a snapshot)."
  [^js body inline]
  (if-let [url (aget body "snapshot")]
    (-> (js/fetch url #js {:credentials "omit"})
        (.then (fn [^js res]
                 (if (.-ok res)
                   (.then (.json res)
                          (fn [^js snapshot]
                            (aset body "items" (.concat (aget snapshot "items") (or (aget body "items") #js [])))
                            body))
                   (inline)))))
    body))

(defn- fetch-sync
  "items.sync since `since`, as the raw JSON answer. A guest (someone a board
  or folder is shared with, who is not a member of its workspace) reads the
  shared item and what in it changed since `since` (items.sync-shared;
  everything from 0) instead. A first load (from 0) comes as a snapshot,
  unless `snapshot?` is false."
  ([workspace-id since] (fetch-sync workspace-id since (zero? since)))
  ([workspace-id since snapshot?]
  (-> (js/fetch (if-let [item-id (:guest-item @state)] "/api/items.sync-shared" "/api/items.sync")
                #js {:method "POST" :credentials "same-origin"
                     :headers #js {"content-type" "application/json"}
                     :body (js/JSON.stringify
                            #js {:params (if-let [item-id (:guest-item @state)]
                                           #js {"item-id" (str item-id) "since" since "snapshot?" snapshot?}
                                           #js {"workspace-id" (str workspace-id) "since" since "snapshot?" snapshot?})})})
      (.then (fn [^js res]
               (when (= 401 (.-status res)) (api/go-to-login!))
               (cond
                 (.-ok res) (.json res)
                 (= 403 (.-status res))
                 (-> (.json res)
                     (.catch (fn [_] #js {}))
                     (.then (fn [^js body]
                              (when (= "totp-setup-required" (.-error body)) (api/go-to-2fa-setup!))
                              (throw (doto (js/Error. (str "items.sync: " (.-status res))) (aset "status" (.-status res)))))))
                 :else (throw (doto (js/Error. (str "items.sync: " (.-status res))) (aset "status" (.-status res)))))))
      (.then #(with-snapshot % (fn [] (fetch-sync workspace-id since false)))))))

(defn load-items
  "All items of `workspace-id` (items.sync from 0), as client items, with the
  access the members' settings give (read with them, so nothing is written
  where the user may only read); remembers them as what the server has."
  [workspace-id access]
  (swap! state assoc :workspace-id workspace-id :guest-item nil :access access :known {} :pending {} :inflight [] :acked {} :on-server #{} :base {} :sent {} :stag 0
         :member-access {})
  (-> (js/Promise.all #js [(fetch-sync workspace-id 0)
                           (-> (api/service! "items.member-access-map" {:workspace-id workspace-id}) (.catch (fn [_] {})))])
      (.then (fn [^js both]
               (let [body (aget both 0)]
                 (swap! state assoc :member-access (member-access-of (aget both 1)))
                 (note-stag! (aget body "stag"))
                 (with-member-access (mapv #(wire/wire->item % workspace-id access) (aget body "items"))))))))

(defn load-shared-items
  "The shared item `item-id` and what is in it, for a guest (items.sync-shared):
  a promise of {:role \"viewer\"|\"member\" :workspace-id :items}, the items
  as client items of the access the role gives. Live sync then follows the
  item (`/api/events.sub?item-id=`) instead of a workspace."
  [item-id]
  (swap! state assoc :guest-item item-id :known {} :pending {} :inflight [] :acked {} :on-server #{} :base {} :sent {} :stag 0)
  (-> (fetch-sync nil 0)
      (.then (fn [^js body]
               (note-stag! (aget body "stag"))
               (let [role (aget body "role")
                     access (case role "member" :readwrite "commenter" :comment :read)
                     wire-items (array-seq (aget body "items"))
                     workspace-id (some-> (first wire-items) (aget "workspace-id") uuid)]
                 (swap! state assoc :workspace-id workspace-id :access access)
                 {:role role :workspace-id workspace-id
                  :items (mapv #(wire/wire->item % workspace-id access) wire-items)})))))

(defn remember-loaded!
  "Records the store's items as what the server has (after boot, which may
  have added items of its own: those are written)."
  [db loaded]
  (remember! loaded)
  (set-base! loaded)
  (queue! (changed-items nil db (:known @state))))

(defn- read-from
  "The stag to read what changed from: the lowest this client may lack
  (`since`: what the server says may have been missed)."
  [{:keys [stag rooms room-stags behind]} since]
  (reduce min stag (cond-> (keep #(get room-stags %) (keys rooms))
                     behind (conj (dec behind))
                     (number? since) (conj since))))

(defn- sync-since!
  "Reads what changed since this client last heard (from `since` at the
  latest)."
  ([] (sync-since! nil))
  ([since]
   (let [{:keys [workspace-id behind] :as s} @state
         from (max 0 (read-from s since))]
     ;; Told of boards' changes from now on, they are read again later.
     (swap! state assoc :behind nil)
     (-> (fetch-sync workspace-id from)
         (.then (fn [^js body]
                  (let [stag (aget body "stag")]
                    (note-stag! stag)
                    ;; All up to it is read: the boards open too.
                    (when (number? stag)
                      (swap! state update :room-stags
                             (fn [rs] (into rs (map (fn [[b n]] [b (max n stag)])) rs)))))
                  (when (pos? (.-length (aget body "items")))
                    (flow/dispatch ::apply-remote-items (aget body "items")))))
         (.catch (fn [e]
                   (when behind (swap! state update :behind #(if % (min % behind) behind)))
                   (js/console.warn "items.sync failed" e)))))))

(defn- note-behind! [stag]
  (when (number? stag) (swap! state update :behind #(if % (min % stag) stag))))

(defn- send-rooms!
  "Tells the server the boards open here (rooms per board)."
  []
  (send! {:type "rooms" :board-ids (mapv str (keys (:rooms @state)))}))

(defonce ^:private rooms-timer (atom nil))

(defn- rooms-changed! []
  (when-not @rooms-timer
    (reset! rooms-timer (js/setTimeout (fn [] (reset! rooms-timer nil) (send-rooms!)) 0))))

(defn- rooms-opened!
  "The server opened the rooms `opened` (board ids as strings) of those asked for. One it didn't
  open may not be there yet (a board made here a moment ago, whose write isn't committed when
  the room is asked for): without its room, only its first change would ever be heard (the
  server tells a board's changes once until the rooms are asked for again). It is asked for
  again: after the next write here is committed, and a few times as time goes by."
  [opened]
  (let [missing (remove opened (keys (:rooms @state)))
        tries (:rooms-retries @state 0)]
    (if (seq missing)
      (do (swap! state assoc :rooms-missing true :rooms-retries (inc tries))
          (when (< tries 6)
            (js/setTimeout rooms-changed! (* 250 (js/Math.pow 2 tries)))))
      (swap! state assoc :rooms-missing false :rooms-retries 0))))

(defn watch!
  "A view has board `board-id` open: its objects are heard as they change."
  [board-id]
  (let [id (str board-id)]
    (swap! state update-in [:rooms id] (fnil inc 0))
    (when (= 1 (get-in @state [:rooms id])) (rooms-changed!))))

(defn unwatch!
  "A view closed board `board-id`."
  [board-id]
  (let [id (str board-id)
        n (dec (get-in @state [:rooms id] 1))]
    (if (pos? n)
      (swap! state assoc-in [:rooms id] n)
      (do (swap! state (fn [s] (-> s (update :rooms dissoc id) (update :room-stags dissoc id))))
          (rooms-changed!)))))

(defn set-presences
  "The presence of connections on `board-id`: [connection user-id state]s; a
  nil state: the connection is no longer on the board."
  [db board-id presences]
  (reduce (fn [db [connection user-id state]]
            (if (nil? state)
              (mp/remove-connection db connection)
              (mp/set-presence db board-id connection user-id state)))
          db presences))

(flow/reg-event ::set-presences set-presences)

;; Each connection's presence as the server sent it: its whole state, then
;; only what changed (a field gone: null), or null when it left the board.
(defonce ^:private presence-states (atom {}))

(defn- track-motion!
  "The motion in a presence entry (`delta`: the fields it changes; `before`:
  the connection's state until now) into its tracks (board.multiplayer.smooth),
  stamped with the sender's time `t`, heard at `at`."
  [connection board-id before delta at]
  (let [t (:t delta)
        num? (fn [& xs] (every? number? xs))]
    (when (contains? delta :pos)
      (let [{:keys [x y]} (:pos delta)]
        (if (num? x y) (smooth/push! connection :pos t [x y] at) (smooth/end! connection :pos))))
    (when (contains? delta :moving)
      (let [{:keys [ids delta]} (:moving delta)]
        (if (seq ids)
          (let [{:keys [x y]} delta]
            ;; Another move: its own track, from its start.
            (when (not= ids (get-in before [:moving :ids])) (smooth/end! connection :move))
            (smooth/push! connection :move t (if (num? x y) [x y] [0 0]) at))
          (smooth/end! connection :move))))
    ;; Resizing (beyond the original): the selection's rect as it goes.
    (when (contains? delta :resizing)
      (let [{:keys [ids to]} (:resizing delta)
            {:keys [x y width height]} to]
        (if (and (seq ids) (num? x y width height))
          (do (when (not= ids (get-in before [:resizing :ids])) (smooth/end! connection :resize))
              (smooth/push! connection :resize t [x y width height] at))
          (smooth/end! connection :resize))))
    ;; A stroke being drawn (beyond the original): its points as they come.
    (when (contains? delta :stroke)
      (strokes/heard! connection board-id (:stroke delta) t at))
    (when (contains? delta :view)
      (let [{:keys [x y width height]} (:view delta)]
        (when (num? x y width height) (smooth/push! connection :view t [x y width height] at))))))

(defn- presence-entry
  "[connection user-id state] for a `presences` entry, its state the whole
  state now (merged with what came before unless the entry is `full`). A
  delta entry may leave out the user id, said with the whole state."
  [at board-id ^js p]
  (let [connection (aget p "connection")
        raw (aget p "state")]
    (if (nil? raw)
      (do (swap! presence-states dissoc connection)
          (smooth/forget! connection)
          (strokes/forget! connection)
          [connection nil nil])
      (let [delta (js->clj raw :keywordize-keys true)
            {before :state known-user :user-id} (get @presence-states connection)
            state (if (aget p "full") delta (merge before delta))
            state (into {} (remove (comp nil? val)) state)
            user-id (or (some-> (aget p "user-id") uuid) known-user)]
        (track-motion! connection board-id before (if (aget p "full") (merge (zipmap (keys before) (repeat nil)) delta) delta) at)
        (swap! presence-states assoc connection {:state state :user-id user-id})
        [connection user-id state]))))

;; Others' presence, applied once a frame (the frame loop of board.multiplayer.smooth
;; takes it, before it draws) rather than as each message comes: their motion goes
;; into its tracks as it comes; the rest (who is there, what they select…) is drawn
;; at most once a frame, however many messages came in it. [board-id entries]s.
(defonce ^:private presence-queue (atom []))

(defn set-presences-queued
  "The presences queued (`queued`: [board-id entries]s), in order."
  [db queued]
  (reduce (fn [db [board-id entries]] (set-presences db board-id entries)) db queued))

(flow/reg-event ::set-presences-queued set-presences-queued)

(defn- apply-presences! [_]
  (let [q @presence-queue]
    (when (seq q)
      (reset! presence-queue [])
      (flow/dispatch-sync ::set-presences-queued q)
      ;; Their moves, if any, move the objects here too; what moves is drawn every frame.
      (flow/dispatch-sync :board.multiplayer.moves/sync)))
  false)

(defonce ^:private presence-applier (smooth/on-frame! ::presences apply-presences!))

(defn- queue-presences! [board-id entries]
  (swap! presence-queue conj [board-id entries])
  ;; (A hidden page draws no frames: as it comes.)
  (if (.-hidden js/document)
    (apply-presences! nil)
    (smooth/kick!)))

(defn- on-message [^js e]
  (swap! state assoc :heard-at (js/Date.now))
  (let [at (smooth/now)
        ^js msg (js/JSON.parse (.-data e))]
    (case (.-type msg)
      "hello" (do (swap! state assoc :connection (aget msg "connection"))
                  ;; The boards open here, and the presence this client has (the board it is on),
                  ;; for the others to see: a board opened before the socket was, or before it
                  ;; reconnected, said nothing yet.
                  (send-rooms!)
                  (resend-presence!))
      "items" (do (if-let [board-id (aget msg "board-id")]
                    (when (number? (aget msg "stag"))
                      (swap! state update-in [:room-stags board-id] (fnil max 0) (aget msg "stag")))
                    (note-stag! (aget msg "stag")))
                  (when-not (= (aget msg "origin") (:connection @state))
                    (flow/dispatch ::apply-remote-items (aget msg "items"))))
      ;; Objects on boards not open here changed: read when a board opens; at once if one
      ;; is open (they changed before it was).
      "changed" (do (note-behind! (aget msg "stag"))
                    (when (some #(contains? (:rooms @state) %) (aget msg "board-ids"))
                      (sync-since!)))
      ;; The boards open in the server's rooms (from the stags in `at` on): what changed on
      ;; them before, as told, is read.
      ;; A board's room delivers from its stag in `at` on; what changed before that and after
      ;; what was read of it (all, when its room is new on this socket: after a reconnect, or
      ;; a reload) was told once at most ("changed", once a board until the rooms are asked
      ;; for): a change of ours, written as the socket opened, used that up, and others'
      ;; changes after it were never read. They are read now.
      "opened" (let [at (select-keys (js->clj (aget msg "at")) (keys (:rooms @state)))
                     gap? (some (fn [[b from]] (let [heard (get-in @state [:room-stags b])] (or (nil? heard) (< heard from)))) at)]
                 (swap! state update :room-stags (fn [rs] (merge-with (fn [heard from] heard) rs at)))
                 (rooms-opened! (set (keys (js->clj (aget msg "at")))))
                 (when (or gap? (:behind @state)) (sync-since!)))
      "resync" (sync-since! (aget msg "since"))
      "account" (flow/dispatch (keyword "account.state.events" "account-event") (aget msg "event")
                               (some-> (aget msg "workspace-id") uuid))
      "voting" (flow/dispatch (keyword "board.voting.state" "session-changed") (uuid (aget msg "board-id")))
      ;; Everyone's latest presence on a board, gathered by the server (ours among it).
      ;; The presence near this client's view on its board, gathered by the
      ;; server; others' as who they are (server/src/presence.rs).
      "presences" (let [{me :connection past :past-connections} @state
                        others (remove #(let [c (aget % "connection")] (or (= me c) (contains? past c)))
                                       (aget msg "presences"))
                        watching (aget msg "watching")]
                    ;; How many watch in a crowd (this client among them, if it can't edit).
                    (when (number? watching)
                      (swap! state assoc :watching watching)
                      (flow/dispatch ::mp/set-watching (uuid (aget msg "board-id"))
                                     (if (= :readwrite (:access @state)) watching (max 0 (dec watching)))))
                    (when (seq others)
                      (let [board-id (uuid (aget msg "board-id"))]
                        (queue-presences! board-id (mapv (partial presence-entry at board-id) others)))
                      (smooth/handled!)))
      "left" (do (smooth/forget! (aget msg "connection"))
                 (strokes/forget! (aget msg "connection"))
                 ;; (What was queued of it goes too: it would come back.)
                 (swap! presence-queue (fn [q] (mapv (fn [[b es]] [b (filterv #(not= (aget msg "connection") (first %)) es)]) q)))
                 (swap! presence-states dissoc (aget msg "connection"))
                 (flow/dispatch ::mp/remove-connection (aget msg "connection"))
                 (flow/dispatch :board.multiplayer.moves/sync)
                 (smooth/kick!))
      ;; A diff of ours that landed over others' changes comes back as the server merged it.
      "written" (do (written! (aget msg "stag"))
                    ;; A board the server couldn't open yet may be one this write just made.
                    (when (:rooms-missing @state) (rooms-changed!))
                    (when-let [merged (aget msg "merged")]
                      (when (pos? (.-length merged))
                        (flow/dispatch-sync ::apply-remote-items merged :merged)))
                    ;; What we wrote that someone had deleted meanwhile stays deleted: here too.
                    (when-let [deleted (aget msg "deleted")]
                      (flow/dispatch ::apply-remote-items deleted :deleted))
                    (when-let [limits (aget msg "limits")]
                      (flow/dispatch :workspace.state.get/set-limits (:workspace-id @state) (api/<-json-value limits))))
      "error" (do (js/console.warn "Sync error:" (aget msg "message"))
                  (cond
                    (= "object-limit-reached" (aget msg "code")) (reject-new-objects!)
                    (str/includes? (str (aget msg "message")) "diff of an item") nil
                    :else (refused! (aget msg "message")))
                  ;; A diff of an item the server hasn't: the whole items are written instead.
                  (when (str/includes? (str (aget msg "message")) "diff of an item")
                    (swap! state (fn [{:keys [inflight] :as s}]
                                   (let [batch (first inflight)]
                                     (-> s (update :on-server #(apply disj % (keys batch)))
                                         (update :base #(apply dissoc % (keys batch)))
                                         (update :sent #(apply dissoc % (keys batch)))
                                         (update :pending merge batch)))))
                    (schedule-flush!))
                  (written! nil))
      nil)))

(defn set-access
  "The user's access to the open workspace changed (:readwrite, :comment or :read):
  its items take it, and writes held back for want of it go out."
  [db access]
  (swap! state assoc :access access)
  (when (contains? #{:readwrite :comment} access) (js/setTimeout flush! 0))
  (reduce (fn [db item]
            (if (contains? container-types (:item-type item))
              (items/upsert-item db (assoc item :access access))
              db))
          db (items/all-items db)))

(declare connect!)

(defn- reconnect-later! []
  (let [attempt (:attempt (swap! state update :attempt inc))
        delay (min 30000 (* 500 (js/Math.pow 2 (min attempt 6))))]
    (js/setTimeout connect! delay)))

(defn connect!
  "Opens the live sync socket for the active workspace; reconnects when it
  closes."
  []
  (let [{:keys [workspace-id guest-item]} @state
        proto (if (= "https:" js/location.protocol) "wss:" "ws:")
        socket (js/WebSocket. (str proto "//" js/location.host "/api/events.sub?rooms=1&"
                                   (if guest-item (str "item-id=" guest-item) (str "workspace-id=" workspace-id))))]
    (swap! state assoc :socket socket)
    (set! (.-onopen socket)
          (fn []
            (swap! state assoc :attempt 0 :heard-at (js/Date.now))
            ;; Catch up on what was missed while connecting, then write.
            (sync-since!)
            (flush!)))
    (set! (.-onmessage socket) on-message)
    (set! (.-onclose socket)
          (fn []
            (when (identical? socket (:socket @state))
              ;; (The connection is remembered: until the server lets it go, its presence
              ;; would come back as someone else's.)
              (swap! state (fn [s] (-> s (update :past-connections (fnil conj #{}) (:connection s))
                                       (assoc :socket nil :connection nil))))
              (requeue-inflight!)
              (reset! presence-states {})
              (reset! presence-queue [])
              (smooth/forget-all!)
              (strokes/forget-all!)
              (flow/dispatch ::mp/clear-presence)
              (flow/dispatch :board.multiplayer.moves/sync)
              (reconnect-later!))))))

(defn drop-connection!
  "Closes the socket as a network failure would (it reconnects). For tests."
  []
  (some-> ^js (:socket @state) .close))

(defn- warn-before-unload
  "Leaving the page (a reload, closing the tab) with changes not yet written
  or acknowledged sends what is waiting at once and asks the browser to
  warn, so a quick reload doesn't drop the last edits. Original: the
  beforeunload listener (Wzg) on the sync status (Vzg)."
  [^js e]
  (when (saving?)
    (flush!)
    (.preventDefault e)
    (set! (.-returnValue e) "")))

;; A socket that died without closing (the computer asleep, the network gone) says
;; nothing, not even the answer to a ping: it is closed, and so reconnects.
(def ^:private silent-ms 90000)

(defn- ping! []
  (let [{:keys [socket heard-at]} @state]
    (if (and socket heard-at (> (- (js/Date.now) heard-at) silent-ms))
      ;; (Its close event may be long in coming: it is let go of at once.)
      (let [^js socket socket close (.-onclose socket)]
        (set! (.-onmessage socket) nil)
        (close)
        (.close socket))
      (send! {:type "ping"}))))

(defn start!
  "Starts live sync for the store in `db` (just booted from `loaded`)."
  [db loaded]
  (remember-loaded! db loaded)
  (watch-store!)
  (connect!)
  (js/setInterval ping! 30000)
  (.addEventListener js/window "online" flush!)
  (.addEventListener js/window "beforeunload" warn-before-unload))

;; ---------------------------------------------------------------------------
;; Presence


;; What this client shares on its board goes out as it changes, at most once
;; an interval (`interval-ms`): the first change at once, the changes after it
;; together when the interval is up (a leading and trailing throttle, as the
;; original's per-message throttle Qjc). A message is what changed since the
;; last one (`delta`, a field gone: null; the board the last one's), the whole
;; state when the board or the socket is new; each with the time it is sent
;; (`t`, this client's clock, ms: the state is the latest, so it is still so
;; then), by which the others play it back smoothly (board.multiplayer.smooth).
;; docs/REALTIME.md.

(defonce ^:private presence (atom {:latest nil :timer nil :sent nil :sent-at -1e9}))

(defn- interval-ms
  "How often presence may go out, by how many are on the board, as the
  original (60, 30, 20, 10 and 5 a second, Qjc): the fewer, the more often.
  With up to 15 others the server sends it on as it comes (hub.rs, SMALL_ROOM),
  so every message shortens how far in the past the others draw this client
  (their buffer is at least the time between messages, board.multiplayer.smooth);
  with more, the server gathers it every 50 ms and more often would be lost.
  Those who can't edit, in a crowd of watchers, are seen by nobody
  (server/src/presence.rs): 4 a second keeps what they hear near their view."
  []
  (let [{:keys [access watching]} @state
        people (+ (count @presence-states) (or watching 0))]
    (cond
      (and (not= :readwrite access) (pos? (or watching 0))) 250
      (> people 100) 200
      (>= people 50) 100
      (>= people 16) 50
      (> people 5) 33
      :else 16)))

(defn- changes
  "The fields of `now` that differ from `before`, those gone as nil."
  [before now]
  (merge (into {} (keep (fn [k] (when-not (contains? now k) [k nil]))) (keys before))
         (into {} (remove (fn [[k v]] (= v (get before k)))) now)))

(defn- send-presence-now! []
  (let [{:keys [latest sent]} @presence
        at (js/Math.round (js/performance.now))]
    (swap! presence assoc :timer nil)
    (when (and latest (not= latest sent))
      (let [msg (if (and sent (= (:board-id sent) (:board-id latest)))
                  {:type "presence" :delta (assoc (changes (:state sent) (:state latest)) :t at)}
                  {:type "presence" :board-id (:board-id latest) :state (assoc (:state latest) :t at)})]
        (when (send! msg)
          (swap! presence assoc :sent latest :sent-at (js/performance.now)))))))

(defn- resend-presence!
  "Sends the latest presence again over the new connection (whole)."
  []
  (swap! presence assoc :sent nil :sent-at -1e9)
  (when (:latest @presence) (send-presence-now!)))

(defn send-presence!
  "Shares this client's state on `board-id`: {:pos :selection :name :view
  :following}. Throttled (see `interval-ms`); `now?`: at once (a move
  starting: the frame that follows it is a long one)."
  [board-id own & {:keys [now?]}]
  (swap! presence assoc :latest {:board-id (str board-id) :state own})
  (let [{:keys [timer sent-at]} @presence
        wait (- (+ sent-at (interval-ms)) (js/performance.now))]
    (cond
      (or now? (<= wait 0)) (do (some-> timer js/clearTimeout) (send-presence-now!))
      (not timer) (swap! presence assoc :timer (js/setTimeout send-presence-now! wait)))))
