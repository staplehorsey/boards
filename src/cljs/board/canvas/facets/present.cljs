(ns board.canvas.facets.present
  "While presenting, paints a filled slide's color behind the board and hides
  the objects in view that the slide doesn't show. Original:
  board.canvas.facets.present (main.js:341336-341350, 503043-503048)."
  (:require ["/red/canvas/index.js" :as unicanvas]
            [board.canvas.facet :as facet]
            [board.object.state.bounds]
            [board.present.api]
            [board.present.state :as present]
            [board.viewport.state :as viewport]
            [uni.flow :as flow :refer [<sub]]))

(flow/reg-sub ::hide-object-ids
              ;; Original: NXh.
              (fn [db {:keys [file-id] :as vk}]
                ;; Only while presenting: the visible ids are found by scanning the board,
                ;; which this subscription (of the whole db) would do after every change.
                (when-let [visible (when (flow/sub db :board.present.api/presenting? vk)
                                     (flow/sub db ::present/visible-object-ids vk))]
                  (let [r (flow/sub db ::viewport/visible-canvas-rect vk)]
                    (set (remove visible (flow/sub db :board.object.state.bounds/objects-touching-rect file-id r)))))))

(flow/reg-sub ::hide-object-id?
              ;; Original: OXh.
              (fn [ids _ id] (contains? ids id))
              (fn [vk _] [::hide-object-ids vk]))

(defn add [instance]
  (let [vk (facet/viewport-key instance)
        ^js uc (facet/uc instance)
        ^js layer (unicanvas/createFillLayer uc "#F0F4F7")
        f (assoc (facet/facet :present) :bg-layer layer)]
    (facet/track! f :background-color
                  (fn []
                    (if-let [color (<sub ::present/background-color vk)]
                      (do (.setColor layer color) (.setHidden layer false))
                      (.setHidden layer true))))
    (facet/add-facet instance f)))
