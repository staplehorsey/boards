(ns page.history.state
  "A doc's time machine: the pane looks at the doc as each change of its log
  left it, with what the change altered marked, and can restore that version
  or make a new doc of it. The session (the log, the selected change, playing
  through them) is the board's (board.history.state), keyed by the pane. A
  change of a doc carries the doc as it was saved, so the snapshot is that,
  where a board's is rebuilt from its objects. Original: page.history.state
  (selected-snapshot tEm, restore-snapshot cvm, fork-snapshot cTj,
  highlight-ranges t5l; main.js:338580, 345108, 353560-353590)."
  (:require [board.history.state :as history]
            [board.text.layout :as layout]
            [file.model :as file]
            [file.state.create :as create]
            [items.state :as items]
            [page.state :as page]
            [uni.flow :as flow]))

(defn- change-of [{:keys [entries]} ktag]
  (some #(when (= ktag (:ktag %)) %) entries))

(defn- doc-after
  "The doc as change `entry` saved it."
  [entry]
  (if (= :deleted (:type entry)) (:before entry) (:item entry)))

(flow/reg-sub ::snapshot
              ;; The doc item at the selected change, or nil. Original: selected-snapshot (tEm).
              (fn [session _]
                (when-let [ktag (:selected session)]
                  (some-> (change-of session ktag) doc-after)))
              (fn [pane-id] [:board.history.state/session pane-id]))

(flow/reg-sub ::before-snapshot
              ;; The doc just before the selected change: the change before it in
              ;; the log, or what the change itself records as before.
              (fn [session _]
                (when-let [ktag (:selected session)]
                  (let [{:keys [entries]} session
                        i (first (keep-indexed (fn [i e] (when (= ktag (:ktag e)) i)) entries))
                        entry (when i (nth entries i))]
                    (or (:before entry)
                        (when (and i (pos? i)) (doc-after (nth entries (dec i))))))))
              (fn [pane-id] [:board.history.state/session pane-id]))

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
      (-> (page/save db (assoc-in current [:data :content] (get-in snapshot [:data :content])))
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
      (let [data (select-keys (:data snapshot) [:title :content])
            new-file (-> (file/new-file parent :page {})
                         (update :data merge data))]
        (create/create-file db new-file {})))))

(flow/reg-event ::fork-snapshot fork-snapshot)
