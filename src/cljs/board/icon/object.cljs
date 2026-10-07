(ns board.icon.object
  "Icons on the board: the :icon object of the icon tool (96px, multicolor, filled or outline,
  with an optional caption under it) and the wireframe's :w-icon (16px, a filled glyph in the
  text color). Both draw an icon of the icon library (icon.state) at the width of their rect.
  Original: the :icon and :w-icon object types (K_e, Rki for new objects; wTe, the renderer
  both use, main.js:240500-240570, 259425, 351887) and their tool methods (469817-469850)."
  (:require [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.resize.state :as resize]
            [board.tool.views :as tool-views]
            [board.wireframe.element.kit :as kit]
            [geom.paper :as paper]
            [uni.flow]))

(def caption-padding-top "Original: mL of the icon types (top 4)." 4)

(defn icon-deco
  "The decoration the icon draws in: a board icon's style, else multicolor; a wireframe icon
  is a filled glyph. Original: gx for :icon, $W.Yi for :w-icon."
  [object]
  (if (= :w-icon (render/object-type object))
    :fill
    (or (get-in object [:data :style :deco]) :multicolor)))

(defn- render-icon
  "The icon of `object` at its rect's width, and its caption, centered under it. The rect is the
  icon's; the text rect is the caption's. Original: wTe."
  [object {:keys [theme]}]
  (let [{:keys [x y width] :as rect} (get-in object [:data :rect])
        size width
        icon-name (get-in object [:data :icon-name])
        color (get-in object [:data :style :color] (if (= :w-icon (render/object-type object)) :default :silver))
        match (render/match-icon icon-name size (icon-deco object))
        text-col (render/text-colors theme color (kit/color-of theme :text-col color))
        px (get render/text-font-sizes (get-in object [:data :style :font-size] :m) 18)
        laid-out (render/lay-out object px nil)
        lines (mapcat :lines laid-out)
        has-text? (render/has-text? object)
        text-w (if has-text? (js/Math.ceil (reduce max 0 (map :width lines))) 0)
        text-h (reduce + 0 (map :height lines))
        text-rect {:x (+ x (/ (- size text-w) 2)) :y (+ y size caption-padding-top) :width text-w :height text-h}
        centered (fn [{:keys [width]}] (+ x (/ (- size width) 2)))]
    (-> object
        (kit/with-block-rects laid-out rect text-rect)
        ;; What the icon outlines: its rect, or with a caption the rect and the caption's box together.
        (update :data (fn [data]
                        (if has-text?
                          (let [{tx :x ty :y tw :width th :height} text-rect
                                right (+ x width) top-of-text ty]
                            (-> data
                                (dissoc :outline-rect)
                                (assoc :outline-path (paper/path [[x y] [right y] [right top-of-text] [(+ tx tw) top-of-text] [(+ tx tw) (+ ty th)]
                                                                  [tx (+ ty th)] [tx top-of-text] [x top-of-text]]
                                                                 true))))
                          (-> data (dissoc :outline-path) (assoc :outline-rect rect)))))
        (update :data assoc
                :text-rect text-rect
                :partition (get-in object [:data :partition])
                ;; Where the caption hangs from, and (without one) what the icon outlines.
                :text-anchor {:x (+ x (/ width 2)) :y (+ y (:height rect))}
                :path (paper/path [[x y] [(+ x size) y] [(+ x size) (+ y (:height rect))] [x (+ y (:height rect))]] true)
                :gfx [:g
                      (when match
                        (render/icon-gfx match {:x x :y y :size size :id (:item-id object)
                                                :color (kit/color-of theme :text-col color)}))
                      (when has-text? (render/text-gfx laid-out (:y text-rect) px centered text-col))]))))

(doseq [t [:icon :w-icon]]
  (defmethod render/render-object t [object ctx] (render-icon object ctx))
  (defmethod resize/min-size t [_] {:width 4 :height 4})
  ;; Original: p6/q6/o6 of the icon types (w3, y3, x3): the placeholder follows the pointer and a
  ;; press places it.
  (defmethod tool-views/tool-mouse-move t [db _ vk info] (add-views/update-placeholder-pos db vk info))
  (defmethod tool-views/tool-mouse-leave t [db _ _ _] (add-views/preadd-leave-canvas db))
  (defmethod tool-views/tool-mouse-down t [_ vk e] (add-views/start-placement! vk e)))

(defmethod add/new-object-data :icon [_ _]
  ;; Original: K_e (the icon's name, deco and the search that found it are put in by the pick).
  {:object-type :icon
   :content (add/template-block :icon #(hash-map (random-uuid) {:tag :p :idx "12" :content []}))
   :style {:color :silver :deco :multicolor}
   :rect {:width 96 :height 96}
   :v 91 :hitboxes nil :ref-item-deps nil})

(defmethod add/new-object-data :w-icon [_ _]
  ;; Original: Rki.
  {:object-type :w-icon
   :content (add/template-block :w-icon #(hash-map (random-uuid) {:tag :p :idx "12" :content []}))
   :style {:color :default}
   :rect {:width 16 :height 16}
   :v 91 :hitboxes nil :ref-item-deps nil})

(defn icon-object-update
  "The new icon object of a pick: `object` (the placeholder) with the icon, the deco it was
  picked in and the search that found it."
  [object {:keys [icon-name deco search]}]
  (cond-> (assoc-in object [:data :icon-name] icon-name)
    deco (assoc-in [:data :style :deco] deco)
    (seq search) (assoc-in [:data :search] search)))
