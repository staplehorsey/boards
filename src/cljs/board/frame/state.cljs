(ns board.frame.state
  "Picking a frame type to place. Original: board.frame.state (Lki, Imf;
  main.js:472482-472505)."
  (:require [board.movable.state.add :as add]
            [board.object.state.default-style :as default-style]
            [board.placeholder.state :as placeholder]
            [items.state.select :as select]
            [uni.flow :as flow]))

(defn select-frame
  "Makes `frame` (a picker entry) the frame the active frame tool places, with
  a hidden placeholder of it; with nil, forgets it. Original: Lki (Gmf).
  The original also records a :toolbar-item-select usage event (AC); the
  local app sends usage events nowhere."
  [db frame & _]
  (if frame
    (let [object (default-style/with-default-style
                   db {:item-id (random-uuid) :parent-id (select/item-id db) :item-type :object
                       :data (assoc (:data frame) :object-type :frame :v 91)})]
      (-> (placeholder/update-placeholder-object db object :visible? false)
          (update :active-pri-tool assoc :no-object-select? true :cursor add/crosshair-cursor ::selected-frame frame)))
    (update db :active-pri-tool dissoc ::selected-frame)))

(flow/reg-event ::select-frame select-frame)
(flow/reg-sub ::selected-frame (fn [db] (::selected-frame (:active-pri-tool db))))
