(ns board.multiplayer.state
  "Showing other people's cursors. Original: board.multiplayer.state
  (hide-multiplayer-setting DWc, set-hide-multiplayer FWc, the presence
  root VWc and its file-users/file-user-ids/file-user-pos subs).

  With a server, presence (each other connection's pointer and selection on
  a board) arrives through items.realtime.state and is kept here by board
  then connection."
  (:require [account.state.user :as user]
            [board.multiplayer.anonymous :as anonymous]
            [clojure.string :as str]
            [items.state.select]
            [uni.flow :as flow]))

(flow/reg-sub ::hide-multiplayer-setting
              (fn [hide? & _] (boolean hide?))
              (fn [& _] [::user/user-data [:settings :hide-multiplayer?]]))

(defn set-hide-multiplayer [db hide?]
  (user/update-user-data db [:settings :hide-multiplayer?] hide?))

(flow/reg-event ::set-hide-multiplayer set-hide-multiplayer)

;; ---------------------------------------------------------------------------
;; Presence

(def ^:private user-colors
  "Original: $W.Yhc, picked by the user id's first byte modulo 9 (Zhc)."
  {0 "oklch(63% 0.177546 16)" 7 "oklch(58% 0.078269 20)" 1 "oklch(63% 0.232857 322)"
   4 "oklch(61% 0.199751 280)" 6 "oklch(59% 0.043006 81)" 3 "oklch(71% 0.149045 53)"
   2 "oklch(70% 0.1129 184)" 5 "oklch(65% 0.136676 249)" 8 "oklch(52% 0.092082 184)"})

(defn user-color
  "A user's color. Original: Zhc."
  [user-id]
  (let [n (some-> user-id str (subs 0 2) (js/parseInt 16))]
    (or (when (and n (not (js/isNaN n))) (get user-colors (mod n 9)))
        "oklch(85% 0.019119 248)")))

(defn- without-connection [boards connection]
  (into {} (keep (fn [[board users]]
                   (let [users (dissoc users connection)] (when (seq users) [board users]))))
        boards))

(defn- point [p]
  (when (and (number? (:x p)) (number? (:y p))) {:x (:x p) :y (:y p)}))

(defn- object-id [id] (some-> id str not-empty uuid))

(defn- view-rect
  "The part of the board a connection has on screen, when it says so."
  [{:keys [x y width height] :as v}]
  (when (and (every? number? [x y width height]) (pos? width) (pos? height))
    (select-keys v [:x :y :width :height])))

(defn- cell-selection
  "A table's selected cells as a connection sent them ({:anchor [row col]
  :focus [row col] :kind}), when they make sense."
  [{:keys [anchor focus kind]}]
  (let [index? (fn [[r c]] (and (nat-int? r) (nat-int? c)))]
    (when (and (vector? anchor) (vector? focus) (index? anchor) (index? focus))
      {:anchor (vec anchor) :focus (vec focus) :kind (keyword (or kind :cells))})))

(defn- cells-of [cells]
  (into {} (keep (fn [[id sel]] (when-let [sel (cell-selection sel)] [(object-id (cljs.core/name id)) sel]))) cells))

(defn- text-point
  "[block-id offset] of a caret in a doc, as it arrives: [\"id\" n]."
  [[block-id offset]]
  (when-let [id (object-id block-id)]
    (when (number? offset) [id offset])))

(defn- key-point
  "[block-id node-key] of a caret in a doc anchored to the character it follows (nil: the start of
  the block), as it arrives: [\"id\" \"12/ab/\"]."
  [[block-id k]]
  (when-let [id (object-id block-id)]
    (when (or (nil? k) (string? k)) [id k])))

(defn- resizing-of
  "What a connection resizes, as it arrives: {:ids :from :to :horiz :vert
  :symmetric? :lock-aspect?} (rects whole, the sides keywords)."
  [{:keys [ids from to horiz vert symmetric? lock-aspect?]}]
  (let [ids (into [] (keep object-id) ids)]
    (when (and (seq ids) (view-rect from) (view-rect to))
      {:ids ids :from (view-rect from) :to (view-rect to)
       :horiz (keyword horiz) :vert (keyword vert)
       :symmetric? (boolean symmetric?) :lock-aspect? (boolean lock-aspect?)})))

(defn presence-user
  "What a connection's presence message says, as the user shown for it:
  its :pos, :selection (a set of object ids), :cells (the selected cells of
  the tables it has selected: {table-id {:anchor :focus :kind}}), :name, the :view (the board
  rect it has on screen, for following it) and, when set, the object
  it edits (:input-object), the objects it resizes (:resizing, see
  resizing-of), the objects it is moving (:moving {:ids :origin
  :delta}) and the selection rect it drags (:selection-rect {:origin}); in a
  doc, the :anchor and :focus ([block-id offset]) of its selection.
  Object ids arrive as strings; items are keyed by uuid. Someone without a name
  (a visitor) is an animal (board.multiplayer.anonymous): its :name, and its :emoji
  for an avatar."
  [user-id {:keys [pos selection name input-object moving selection-rect view anchor focus cells anchor-key focus-key resizing]}]
  (cond-> {:user-id user-id :name name :color (user-color user-id)
           :pos (point pos)
           :selection (into #{} (keep object-id) selection)}
    (and (text-point anchor) (text-point focus)) (assoc :anchor (text-point anchor) :focus (text-point focus))
    ;; The same carets as the characters they follow (node keys), which stay right as the text changes.
    (and (vector? anchor-key) (vector? focus-key) (key-point anchor-key) (key-point focus-key))
    (assoc :anchor-key (key-point anchor-key) :focus-key (key-point focus-key))
    (view-rect view) (assoc :view (view-rect view))
    (seq (cells-of cells)) (assoc :cells (cells-of cells))
    (object-id input-object) (assoc :input-object (object-id input-object))
    (seq (:ids moving)) (assoc :moving {:ids (into [] (keep object-id) (:ids moving))
                                        :origin (point (:origin moving))
                                        :delta (or (point (:delta moving)) {:x 0 :y 0})})
    (point (:origin selection-rect)) (assoc :selection-rect {:origin (point (:origin selection-rect))})
    (resizing-of resizing) (assoc :resizing (resizing-of resizing))
    (and (str/blank? name) user-id) (merge (select-keys (anonymous/animal user-id) [:name :emoji]))))

(defn set-presence
  "Connection `connection` of `user-id` is on `board-id` (and no other
  board), with the state it shared (see presence-user)."
  [db board-id connection user-id state]
  (-> db
      (update ::mp without-connection connection)
      (assoc-in [::mp board-id connection] (presence-user user-id state))))

(defn remove-connection [db connection] (update db ::mp without-connection connection))

(defn clear-presence [db] (dissoc db ::mp ::following ::watching))

(defn set-watching
  "How many others watch board `board-id` in a crowd, not listed one by one
  (server/src/presence.rs)."
  [db board-id n]
  (assoc-in db [::watching board-id] n))

(flow/reg-event ::set-presence set-presence)
(flow/reg-event ::set-watching set-watching)
(flow/reg-sub ::watching (fn [db file-id] (get-in db [::watching file-id] 0)))
(flow/reg-event ::remove-connection remove-connection)
(flow/reg-event ::clear-presence clear-presence)

(flow/reg-sub ::root ::mp)
(flow/reg-sub ::file-users (fn [root file-id] (get root file-id)) [::root])
(flow/reg-sub ::file-user-ids (fn [users _] (keys users)) (fn [file-id] [::file-users file-id]))
(flow/reg-sub ::file-user (fn [users _ connection] (get users connection)) (fn [file-id _] [::file-users file-id]))
(flow/reg-sub ::file-user-pos (fn [user _ _] (:pos user)) (fn [file-id connection] [::file-user file-id connection]))

;; ---------------------------------------------------------------------------
;; Following someone: this client's view of a board then goes where the
;; followed connection's view goes (board.multiplayer.views/follow-controller),
;; until this client moves its own view or the person leaves. Original: Ckc/Ikc
;; (follow and unfollow a connection of the open file) and Akc (is following).

(flow/reg-sub ::following (fn [db file-id] (get-in db [::following file-id])))

(defn follow
  "Starts following `connection` on board `file-id`."
  [db file-id connection]
  (assoc-in db [::following file-id] connection))

(defn unfollow [db file-id] (update db ::following dissoc file-id))

(flow/reg-event ::follow follow)
(flow/reg-event ::unfollow unfollow)

;; ---------------------------------------------------------------------------
;; What this client tells the others (the original's QG messages, each kept
;; here as local state that board.multiplayer.views sends as the board's
;; presence): its pointer (1, 2), the object it edits (26), the objects it
;; moves (17, 18, 19) and the selection rect it drags (20, 21).

(defn- selected-file [db] (flow/sub db :items.state.select/item-id))

(defn- update-local [db file-id f & args]
  (if file-id (apply update-in db [::local file-id] f args) db))

(flow/reg-sub ::local-presence (fn [local file-id] (get local file-id)) [::local])
(flow/reg-sub ::local ::local)

(defn notify-pointer-pos
  "The pointer is at board point `pos` of viewport `viewport-id` (nil when
  it is off the canvas). Original: notify-pointer-pos (TWc)."
  [db file-id _viewport-id pos]
  (update-local db file-id assoc :pos pos))

(flow/reg-event ::notify-pointer-pos notify-pointer-pos)

(defn notify-input-object
  "The object being edited is `id` (nil once the edit ended). Original: RWc
  with QWc."
  [db id]
  (update-local db (selected-file db) #(if id (assoc % :input-object id) (dissoc % :input-object))))

(flow/reg-event ::notify-input-object notify-input-object)

(defn move-start!
  "Objects `ids` start moving from `origin`. Original: MWc."
  [db ids origin]
  (update-local db (selected-file db) assoc :moving {:ids (mapv str ids) :origin origin}))

(defn move-update!
  "The moving objects are `delta` from where they started. Original: OWc."
  [db delta]
  (update-local db (selected-file db) #(if (:moving %) (assoc-in % [:moving :delta] delta) %)))

(defn move-end!
  "The move ended. Original: PWc."
  [db]
  (update-local db (selected-file db) dissoc :moving))

(flow/reg-event ::move-start! move-start!)
(flow/reg-event ::move-update! move-update!)
(flow/reg-event ::move-end! move-end!)

;; Beyond the original, which shares only moves: resizes and strokes as they go.

(defn resize-update!
  "Objects are being resized: {:ids :from (the selection's rect as the
  resize began) :to (as it is now) :horiz :vert :symmetric? :lock-aspect?}."
  [db info]
  (update-local db (selected-file db) assoc :resizing info))

(defn resize-end!
  "The resize ended (or was cancelled)."
  [db]
  (update-local db (selected-file db) dissoc :resizing))

(defn stroke-update!
  "A freehand stroke is being drawn: {:id :kind :color :deco :from :pts}, its
  last points (from index :from), as [x y]s."
  [db stroke]
  (update-local db (selected-file db) assoc :stroke stroke))

(defn stroke-end!
  [db]
  (update-local db (selected-file db) dissoc :stroke))

(defn selection-rect-start
  "A selection rect is dragged from `origin`. Original: mNf."
  [db origin]
  (update-local db (selected-file db) assoc :selection-rect {:origin origin}))

(defn selection-rect-end
  "Original: nNf."
  [db]
  (update-local db (selected-file db) dissoc :selection-rect))
