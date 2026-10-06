(ns board.wireframe.element.objects
  "The wireframe components that can be placed: rectangles, circles, images,
  avatars and videos (:w-shape), buttons (:w-button) and text inputs
  (:w-input): their new objects and how they draw. Original: the wireframe
  element catalog $Se (main.js:465895) and the renderers of D3, k_ and o_
  (main.js:468251-468500).
  TODO(port): the other components (link, annotation, checkbox, radio
  button, dropdown, tabs, textarea, text, slider, progress bar, overlay,
  table, switch, tooltip, stars, map, tag), the icon of images, avatars and
  videos (it comes from the icon index), and the components' states and
  sizes in the context bar."
  (:require [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.text.layout :as layout]
            [board.tool.views :as tool-views]
            [geom.paper :as paper]
            [theme.model.token :as token]))

;; ---------------------------------------------------------------------------
;; New objects. Original: the :qf of each catalog entry, with the block made
;; once and shared by the placements of a tool (as for shapes).

(defn- text-block [text]
  (add/template-block [:element text] #(add/block text)))

(defmethod add/new-object-data :w-shape [{:keys [element]} _]
  (let [[shape-type style rect icon]
        (case element
          :rect [:rect {:deco :outline :color :white} {:width 240 :height 168}]
          :ellipse [:ellipse {:deco :outline :color :white} {:width 120 :height 120}]
          :image [:rect {:deco :fill :color :silver} {:width 240 :height 168} "image-02"]
          :avatar [:ellipse {:deco :fill :color :silver} {:width 48 :height 48} "single-01"]
          :video [:rect {:deco :fill :color :silver} {:width 552 :height 312} "circle-right-09"])]
    (cond-> {:object-type :w-shape :shape-type shape-type :style style :rect rect :v 91}
      icon (assoc :icon-name icon))))

(defmethod add/new-object-data :w-button [_ _]
  {:object-type :w-button :autosize true :content (text-block "Button") :icon-placement :left :state :normal :size :m
   :style {:color :default :deco :fill} :hitboxes nil :ref-item-deps nil :rect {:width 88 :height 40} :v 91})

(defmethod add/new-object-data :w-input [_ _]
  {:object-type :w-input :content (text-block nil) :icon-placement :left :state :normal :size :m
   :hitboxes nil :ref-item-deps nil :rect {:width 192 :height 40} :ideal-size {:width 192} :v 91})

;; A button, input and tag open for text on being placed, with a button's
;; text selected. Original: v3 and H1f.
(doseq [t [:w-button :w-input]]
  (defmethod add-views/edit-on-add? t [_] true))

(doseq [t [:w-shape :w-button :w-input]]
  (defmethod tool-views/tool-mouse-move t [db _ vk info] (add-views/update-placeholder-pos db vk info))
  (defmethod tool-views/tool-mouse-leave t [db _ _ _] (add-views/preadd-leave-canvas db))
  (defmethod tool-views/tool-mouse-down t [_ vk e] (add-views/start-placement! vk e)))

;; ---------------------------------------------------------------------------
;; Drawing

(defn- color-of [theme tok color]
  [(token/token-str tok color) (token/token->csscol tok color theme :light)])

(defmethod render/render-object :w-shape [object {:keys [theme]}]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        {:keys [deco color] :or {deco :outline color :white}} (get-in object [:data :style])
        ellipse? (= :ellipse (get-in object [:data :shape-type]))
        outline? (not= :fill deco)
        [fill-tok fill] (color-of theme (if outline? :wf-shape-outline-fill :wf-shape-fill) color)
        [stroke-tok stroke] (when outline? (color-of theme :stroke-outline color))
        attrs (cond-> {:data-fill fill-tok :fill fill}
                outline? (assoc :stroke stroke :data-stroke stroke-tok :stroke-width 2))
        shape (if ellipse?
                [:ellipse (assoc attrs :cx (+ x (/ width 2)) :cy (+ y (/ height 2)) :rx (/ width 2) :ry (/ height 2))]
                [:rect (assoc attrs :x x :y y :width width :height height)])]
    (update object :data assoc
            :path (if ellipse?
                    (render/ellipse-path r)
                    (paper/path [[x y] [(+ x width) y] [(+ x width) (+ y height)] [x (+ y height)]] true))
            :gfx [:g shape nil])))

(def ^:private button-font-size 18)

(defmethod render/render-object :w-button [object {:keys [theme]}]
  ;; A button is as wide as its text and 36 more, 40 high. Original: k_.
  (let [{:keys [x y]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :default)
        laid-out (render/lay-out object button-font-size nil)
        lines (mapcat :lines laid-out)
        text-w (layout/text-width lines)
        w (+ text-w 36)
        h 40
        text-h (layout/lines-height lines)
        top (+ y (/ (- h text-h) 2))
        [bg-tok bg] (color-of theme :bg color)
        text-col [(token/token-str :text-auto color) (token/token->csscol :text-auto color theme :light)]
        text-rect {:x (+ x 18) :y top :width text-w :height text-h}]
    (update object :data assoc
            :rect {:x x :y y :width w :height h}
            :text-rect text-rect
            :gfx [:g nil
                  [:rect {:x (dec x) :y (dec y) :width (+ w 2) :height (+ h 2) :rx 4 :ry 4 :data-fill bg-tok :fill bg}]
                  nil
                  (render/text-gfx laid-out top button-font-size
                                   (fn [{:keys [width]}] (+ x (/ (- w width) 2)))
                                   text-col)])))

(defmethod render/render-object :w-input [object {:keys [theme]}]
  ;; A white box with a border. Original: o_.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        [bg-tok bg] (color-of theme :wf-element-bg :default)
        [border-tok border] (color-of theme :wf-element-border :default)
        laid-out (render/lay-out object button-font-size (- width 26))
        lines (mapcat :lines laid-out)
        text-h (layout/lines-height lines)]
    (update object :data assoc
            :text-rect {:x x :y y :width (- width 40) :height height}
            :gfx [:g
                  [:g
                   [:rect {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2) :rx 2 :ry 2
                           :data-fill bg-tok :fill bg}]
                   [:rect {:x x :y y :width width :height height :rx 3 :ry 3 :fill :none :stroke-width 2
                           :data-stroke border-tok :stroke border}]]
                  nil nil nil nil
                  (when (seq lines)
                    (render/text-gfx laid-out (+ y (/ (- height text-h) 2)) button-font-size
                                     (constantly (+ x 13))
                                     (color-of theme :wf-text :default)))])))
