(ns board.share.state.core
  "The export dialog's settings: the image size, exporting only the selection
  and whether the canvas color is part of the image. Original:
  board.share.state.core (size, set-size, selection-only?, set-selection-only,
  selection-only-enabled?, include-background?, set-include-background?;
  main.js:348100-348310). \"Include background\" is the opposite of the
  original's content-only? (export-transparent?)."
  (:require [board.selection.state]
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
