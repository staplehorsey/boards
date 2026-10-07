(ns board.share.state.core
  "The export dialog's settings: the image size, exporting only the selection
  and whether the canvas color is part of the image. Original:
  board.share.state.core (size, set-size, selection-only?, set-selection-only,
  selection-only-enabled?, include-background?, set-include-background?;
  main.js:348100-348310). \"Include background\" is the opposite of the
  original's content-only? (export-transparent?)."
  (:require [board.selection.state]
            [items.state]
            [board.viewport.state]
            [uni.flow :as flow]))

(flow/reg-sub ::size (fn [db] (get db ::size 1)))
(flow/reg-sub ::selection-only? (fn [db] (boolean (get db ::selection-only?))))
(flow/reg-sub ::include-background? (fn [db] (not (get db ::content-only?))))

(defn selected-ids
  "The selected objects and what is nested in them. Original: P_c."
  [db]
  (when-let [vk (flow/sub db :board.viewport.state/focused-pane-viewport-key)]
    (into #{} (map :item-id) (flow/sub db :board.selection.state/selected-objects-with-children vk))))

(flow/reg-sub ::selection-only-enabled? (fn [db] (boolean (seq (selected-ids db)))))

;; A counter of the changes, which the dialog renders the preview again for (nil
;; until the dialog's first settings are chosen).
(flow/reg-sub ::version (fn [db] (::version db)))
(defn- changed [db] (update db ::version (fnil inc 0)))
(defn forget-version [db] (dissoc db ::version))

(flow/reg-event ::set-size (fn [db size] (changed (assoc db ::size size))))
(flow/reg-event ::set-selection-only (fn [db on?] (changed (assoc db ::selection-only? (boolean on?)))))
(flow/reg-event ::set-include-background? (fn [db on?] (changed (assoc db ::content-only? (not on?)))))

;; ---------------------------------------------------------------------------
;; Exporting the frames

(flow/reg-sub ::export-type
              ;; What is exported, :board or :frames. Original: xei (the root of
              ;; board.share.state.download).
              (fn [db] (get db ::export-type :board)))

(flow/reg-sub ::frames-content-only?
              ;; "Content only": a frame's content inside its screen, without a margin.
              ;; Original: vei, which is on until it is switched off.
              (fn [db] (get db ::frames-content-only? true)))

(flow/reg-event ::set-export-type
                ;; Original: yei.
                (fn [db type] (changed (assoc db ::export-type type))))

(flow/reg-event ::set-frames-content-only? (fn [db on?] (assoc db ::frames-content-only? (boolean on?))))

(defn reset-export-type
  "A new dialog exports the board. Original: zei."
  [db]
  (assoc db ::export-type :board))

(defn- frame? [o] (= :frame (get-in o [:data :object-type])))

(defn board-frames
  "The board's frames. Original: the frames of OI."
  [children]
  (filterv #(and (= :object (:item-type %)) (not (:deleted %)) (frame? %)) (vals children)))

(defn selected-frame-ids
  "The ids of the selected frames, including the frames nested in selected objects."
  [db children]
  (let [selected (selected-ids db)]
    (into #{} (comp (filter #(contains? selected (:item-id %))) (map :item-id)) (board-frames children))))

(flow/reg-sub ::frames-selection-enabled?
              ;; Whether a frame is selected, which "Selection only" needs in the frames export.
              ;; Original: KQf with its frames-only option.
              (fn [db board-id]
                (boolean (seq (selected-frame-ids db (flow/sub db :items.state/parent-children board-id))))))

(defn with-descendants
  "The ids of object `id` and everything nested in it. Original: the XDc sub."
  [children id]
  (let [by-parent (group-by #(get-in % [:data :parent-object-id]) (remove :deleted (vals children)))]
    (loop [todo [id] seen #{}]
      (if-let [i (peek todo)]
        (if (seen i)
          (recur (pop todo) seen)
          (recur (into (pop todo) (map :item-id) (by-parent i)) (conj seen i)))
        seen))))

(flow/reg-sub ::download-progress
              ;; nil, or how far the frames export is, 0..1. Original: Hei.
              (fn [db]
                (when-let [{:keys [total done current]} (::download db)]
                  (min 1 (+ (/ done total) (/ (or current 0) total))))))

(flow/reg-sub ::export-error? (fn [db] (boolean (::export-error? db))))
(flow/reg-event ::set-export-error? (fn [db on?] (assoc db ::export-error? (boolean on?))))
(flow/reg-event ::set-download (fn [db download] (if download (assoc db ::download download) (dissoc db ::download))))
(flow/reg-event ::set-download-current
                (fn [db p] (if (::download db) (assoc-in db [::download :current] p) db)))

(flow/reg-sub ::has-frames?
              ;; Whether the board has a frame, which makes the frames export an option.
              (fn [db board-id] (boolean (seq (board-frames (flow/sub db :items.state/parent-children board-id))))))

(flow/reg-sub ::can-export?
              ;; Whether the board has something to export or print. Original: HQf (GQf).
              (fn [db board-id]
                (boolean (some #(and (= :object (:item-type %)) (not (:deleted %)) (get-in % [:data :rect]))
                               (vals (flow/sub db :items.state/parent-children board-id))))))
