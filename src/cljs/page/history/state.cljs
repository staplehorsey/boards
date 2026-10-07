(ns page.history.state
  "A doc's time machine: the pane looks at the doc as each change of its log
  left it, with what the change altered marked, and can restore that version
  or make a new doc of it. The session (the log, the selected change, playing
  through them) is the board's (board.history.state), keyed by the pane. A
  change of a doc carries the doc as it was saved, so the snapshot is that,
  where a board's is rebuilt from its objects. Original: page.history.state
  (selected-snapshot tEm, restore-snapshot cvm, fork-snapshot cTj,
  highlight-ranges t5l; main.js:338580, 345108, 353560-353590)."
  (:require [app.pane.state]
            [board.history.state :as history]
            [board.text.layout :as layout]
            [file.model :as file]
            [file.state.create :as create]
            [items.state :as items]
            [page.state :as page]
            [uni.flow :as flow]))

(defn- doc-entry?
  "Whether a change is to the doc's own file or one of its blocks."
  [{:keys [item before]}]
  (#{:file :block} (:item-type (or item before))))

(defn doc-at-rev
  "The doc as it was at change `ktag`, looking back from `file` and its
  `children` (what it is now): the changes after it are undone, the earliest
  of each item's giving the item as it was before. The doc is its file with
  its blocks as :content."
  [file children entries ktag]
  (let [later (sort-by :ktag (filter #(and (> (:ktag %) ktag) (doc-entry? %)) entries))
        earliest (reduce (fn [m e] (if (contains? m (:item-id e)) m (assoc m (:item-id e) e))) {} later)
        undone (reduce-kv (fn [items id {:keys [before]}] (if before (assoc items id before) (dissoc items id)))
                          (assoc children (:item-id file) file) earliest)]
    (page/hydrate (get undone (:item-id file)) (dissoc undone (:item-id file)))))

(defn doc-at-fwd
  "The doc as it was at change `ktag`, replaying the changes from the first."
  [file entries ktag]
  (let [items (reduce (fn [items {:keys [item-id item]}] (assoc items item-id item))
                      {} (sort-by :ktag (filter #(and (<= (:ktag %) ktag) (doc-entry? %)) entries)))
        file' (or (get items (:item-id file)) (assoc-in file [:data :title] ""))]
    (page/hydrate file' (dissoc items (:item-id file)))))

(defn- doc-at [{:keys [session file children]} ktag]
  (when (and ktag file)
    (if (:reverse? session)
      (doc-at-rev file children (:entries session) ktag)
      (doc-at-fwd file (:entries session) ktag))))

(defn- doc-signals [pane-id]
  {:session [:board.history.state/session pane-id]
   :file [:items.state/item [:app.pane.state/pane-item-id pane-id]]
   :children [:items.state/parent-children [:app.pane.state/pane-item-id pane-id]]})

(flow/reg-sub ::snapshot
              ;; The doc at the selected change, or nil. Original: selected-snapshot (tEm).
              (fn [{:keys [session] :as in} _]
                (doc-at in (:selected session)))
              doc-signals)

(flow/reg-sub ::before-snapshot
              ;; The doc just before the selected change: as of the change before it.
              (fn [{:keys [session] :as in} _]
                (when-let [ktag (:selected session)]
                  (doc-at in (dec ktag))))
              doc-signals)

(defn changed-block-ids
  "The ids of the blocks of `after` whose content is new or differs from
  `before`'s. Original: highlight-ranges (t5l) at the block level."
  [before after]
  (let [old (get-in before [:data :content])]
    (set (for [[id b] (get-in after [:data :content])
               :when (or (nil? (get old id))
                         (not= (layout/block-text b) (layout/block-text (get old id)))
                         (not= (:tag b) (:tag (get old id))))]
           id))))

(flow/reg-sub ::changed-block-ids
              (fn [{:keys [after before]} _]
                (when after (changed-block-ids before after)))
              (fn [pane-id] {:after [::snapshot pane-id] :before [::before-snapshot pane-id]}))

(defn restore-snapshot
  "Makes the doc as the selected change had it, and ends history mode.
  Original: restore-snapshot (cvm)."
  [db pane-id]
  (let [{:keys [file-id]} (flow/sub db :board.history.state/session pane-id)
        snapshot (flow/sub db ::snapshot pane-id)
        current (when file-id (items/get-item db file-id))]
    (if-not (and snapshot current)
      db
      (-> (page/save db (assoc-in (page/editable db file-id) [:data :content] (get-in snapshot [:data :content])))
          (history/exit-history-mode pane-id)))))

(flow/reg-event ::restore-snapshot restore-snapshot)

(defn fork-snapshot
  "Makes a new doc of the selected change's content beside this one and opens
  it. Original: fork-snapshot (cTj)."
  [db pane-id]
  (let [{:keys [file-id]} (flow/sub db :board.history.state/session pane-id)
        snapshot (flow/sub db ::snapshot pane-id)
        current (when file-id (items/get-item db file-id))
        parent (when current (items/get-item db (:parent-id current)))]
    (if-not (and snapshot parent)
      db
      (let [;; (The blocks of the new doc are items of their own: with ids of their own.)
            data (-> (select-keys (:data snapshot) [:title :content])
                     (update :content #(into {} (map (fn [[_ b]] [(random-uuid) b])) %)))
            new-file (-> (file/new-file parent :page {})
                         (update :data merge data))]
        (create/create-file db new-file {})))))

(flow/reg-event ::fork-snapshot fork-snapshot)
