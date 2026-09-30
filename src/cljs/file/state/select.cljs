(ns file.state.select
  "Selecting a file (board or doc)."
  (:require [items.state.imp]
            [items.state.select :as select]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(defn import-id [item] (get-in item [:data :import-id]))

(defmethod select/select-item :file [db item opts]
  (let [previous (flow/sub db ::select/item)]
    (if (not= (:item-id previous) (:item-id item))
      (-> (cond-> db
            ;; A file created by an import finishes loading in the background.
            (import-id item) (flow/dispatch-next :items.state.imp/backend-import item))
          (select/select item opts)
          (hooks/apply-hooks ::did-select-file-hook previous item opts))
      (hooks/apply-hooks db ::did-reselect-file-hook item opts))))

;; The original keeps the three most recently opened files loaded and
;; discards the rest, reloading them from the server when reopened. The local
;; library has no server to reload from, so files are never discarded (see
;; docs/REIMPLEMENTATION.md, deliberate differences); the recency list is kept.
(defmethod select/will-unselect-item :file [db _item next]
  (let [id (:item-id next)
        recent (->> (::recent-file-ids db) (remove #{id}) (cons id) (remove nil?) (take 3) vec)]
    (assoc db ::recent-file-ids recent)))
