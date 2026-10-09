(ns board.object.state.bounds
  "Bounding rects of a board's content."
  (:require [geom.rect :as rect]
            [board.object.state.spatial :as spatial]
            [board.object.state.transient]
            [items.state]
            [uni.flow :as flow]))

;; The original keeps an R-tree spatial index per board
;; (board.object.state.spatial) and reads its root box; the union of object
;; rects is the same rect.
(flow/reg-sub ::content-rect
              (fn [children _]
                (rect/bounding-rect (for [o (vals children)
                                          :when (and (= :object (:item-type o)) (not (:deleted o)))]
                                      (get-in o [:data :rect]))))
              (fn [file-id] [:items.state/parent-children file-id]))

(defn content-bounding-rect
  "The rect around all objects, grown by `margin` (default 1). An empty board
  gives a small placeholder rect unless `no-garbage-rect?`."
  [r _file-id & {:keys [margin no-garbage-rect?]}]
  (if r
    (let [m (or margin 1)] (rect/outset r {:left m :top m :right m :bottom m}))
    (when-not no-garbage-rect? {:x 0 :y 0 :width 42 :height 42})))

(flow/reg-sub ::get-content-bounding-rect content-bounding-rect (fn [file-id & _] [::content-rect file-id]))

;; The original queries the spatial index (BK); this scan finds the same objects.
(flow/reg-sub ::objects-touching-rect
              ;; The spatial index (of the render copies, which hold the saved objects as they
              ;; are drawn) gives the candidates; their saved rects decide. Not a scan of the
              ;; board: a sticky being typed into asks this for each of its sides on every key.
              (fn [{:keys [children index]} _ r]
                (if (rect/rect? r)
                  (for [id (spatial/in-rect index r)
                        :let [o (get children id)
                              or (get-in o [:data :rect])]
                        :when (and o (= :object (:item-type o)) (not (:deleted o)) (rect/rect? or) (rect/intersects? or r))]
                    id)
                  ()))
              (fn [file-id _] {:children [:items.state/parent-children file-id]
                               :index [:board.object.state.transient/spatial file-id]}))
