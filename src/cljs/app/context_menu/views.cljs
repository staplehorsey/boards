(ns app.context-menu.views
  "The layer that shows the open context menu, and the menu box itself.
  Menus fill it through `context-menu*`. Original: app.context-menu.views
  (KEd, LEd, YR, JEd; main.js:222413-222470, 451308-451340)."
  (:require [app.context-menu.state]
            [board.contextbar.views.controls :as c]
            [geom.rect :as rect]
            [red.content-size]
            [red.dom :as dom]
            [red.react :as react]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def layer-id (str (gensym "context-menu-layer-")))

(defmulti context-menu*
  "A menu's contents, by menu id. Original: dS."
  :menu)
(defmethod context-menu* :default [_] nil)

(defn show!
  "Opens menu `menu-id` from a pointer event. Original: YR."
  [^js e menu-id props]
  (.preventDefault e)
  (flow/dispatch :app.context-menu.state/show-context-menu menu-id props
                 {:bounding-rect (dom/bounding-rect (.-target e))
                  :page-xy (when (.-pageX e) {:x (.-pageX e) :y (.-pageY e)})}))

(defn- hide! [uuid] (flow/dispatch :app.context-menu.state/hide-menu uuid))

(defn- close-on-outside-press
  "Calls `on-close` on a press outside the element `el-id` while mounted,
  and on Escape before other shortcuts see it. Original: JEd, and the esc
  binding of the global shortcuts (Qie)."
  [{:keys [el-id on-close]} & children]
  (r/with-let [listener (fn [^js e]
                          (when (and on-close (not (some-> (js/document.getElementById el-id) (.contains (.-target e)))))
                            (on-close e)))
               on-key (fn [^js e]
                        (when (and on-close (= "Escape" (.-key e)))
                          (.preventDefault e)
                          (.stopImmediatePropagation e)
                          (on-close e)))
               _ (.addEventListener js/window "mousedown" listener true)
               _ (.addEventListener js/window "keydown" on-key true)]
    (into [:<>] children)
    (finally
      (.removeEventListener js/window "mousedown" listener true)
      (.removeEventListener js/window "keydown" on-key true))))

(defn- clamp-into
  "`r` moved inside `bounds` (pinned to its far side when wider).
  Original: CZa (AZa, BZa)."
  [r bounds]
  (let [r (if (< (:width bounds) (:width r))
            (assoc r :x (if (<= (rect/right r) (rect/right bounds)) (- (rect/right bounds) (:width r)) (:x bounds)))
            (update r :x + (max 0 (- (rect/left bounds) (rect/left r))) (min 0 (- (rect/right bounds) (rect/right r)))))]
    (if (< (:height bounds) (:height r))
      (assoc r :y (if (<= (rect/bottom r) (rect/bottom bounds)) (- (rect/bottom bounds) (:height r)) (:y bounds)))
      (update r :y + (max 0 (- (rect/top bounds) (rect/top r))) (min 0 (- (rect/bottom bounds) (rect/bottom r)))))))

(defn- pad [r d] (rect/inset r {:left d :right d :top d :bottom d}))

(defn- context-menu
  "The menu box, kept inside the window. Original: KEd."
  [{:keys [pos props uuid] :as menu}]
  (let [el (react/use-ref nil)
        [x set-x] (react/use-state (:left pos))
        [y set-y] (react/use-state (:top pos))
        bounds (if (:desktop-clamp? props)
                 (pad (assoc (<sub :red.content-size/viewport-size) :x 0 :y 0) 6)
                 (pad (<sub :red.content-size/window-rect) 10))]
    (react/use-layout-effect
     (fn []
       (when-let [node (.-current el)]
         (let [r (clamp-into (dom/bounding-rect node) bounds)]
           (set-x (:x r))
           (set-y (:y r))))
       js/undefined)
     #js [pos bounds])
    [close-on-outside-press {:el-id layer-id :on-close #(hide! uuid)}
     [c/popover {:class (cx (css :position :fixed) (css :overflow-y :auto))
                 :ref #(set! (.-current el) %)
                 :style (merge {:max-height (:height bounds) :left x :top y} (:menu-style props))}
      [context-menu* menu]]]))

(defn context-menu-layer
  "Original: LEd."
  [{:keys [class style]}]
  (let [menu (<sub :app.context-menu.state/menu)]
    [:div {:id layer-id
           :class (cx (css :position :fixed :top 0 :left 0 :width 0 :height 0) class)
           :style style
           :on-click #(hide! (:uuid menu))}
     (when menu ^{:key (hash menu)} [:f> context-menu menu])]))
