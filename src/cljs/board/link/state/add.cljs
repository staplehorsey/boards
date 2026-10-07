(ns board.link.state.add
  "Adding a link object. Original: board.link.state.add (tmf, main.js:270810,
  with Xlf placing it)."
  (:require [board.link.object :as link]
            [board.link.state :as state]
            [board.grid.state]
            [board.object.state.add :as object-add]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(defn add-link
  "Adds a link to `url` in the middle of the view (or at `pos`) and selects it,
  closing the popup."
  [db vk url & {:keys [pos]}]
  (let [db (state/close-add-link db)
        file-id (:file-id vk)
        center (or pos (flow/sub db ::viewport/visible-canvas-center vk))
        grid (flow/sub db :board.grid.state/grid-size vk)
        snap (fn [v] (* grid (js/Math.round (/ v grid))))
        object {:item-id (random-uuid) :parent-id file-id :item-type :object
                :data {:object-type :link :link-type :web :url (link/normalize-url url)
                       :enrich-title nil :icon-url nil :v 91
                       :rect {:x (snap (- (:x center) (/ link/icon-size 2))) :y (snap (- (:y center) (/ link/icon-size 2)))
                              :width link/icon-size :height link/icon-size}}}
        db (object-add/add-object db object)]
    (-> (selection/select-object db vk (get-in db [:items file-id :woc :items (:item-id object)]))
        (undo/reg-checkpoint)
        ;; The page's title and icon come from the server (IZe).
        (flow/dispatch-next :board.link.state/enrich file-id (:item-id object)))))

(flow/reg-event ::add-link add-link)

(defn add-object-link
  "Adds the link `object` (made by board.link.item) to its board and selects it."
  [db vk object]
  (let [db (object-add/add-object db object)]
    (selection/select-object db vk (get-in db [:items (:parent-id object) :woc :items (:item-id object)]))))
