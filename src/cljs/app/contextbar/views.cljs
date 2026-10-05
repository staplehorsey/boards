(ns app.contextbar.views
  "A context bar button opening a menu in a popover above (or below) the
  bar: the More menu, the filter selection menu. The menu's rows come from
  app.context-menu.views/context-menu*. Original: Jff, Fff, Eff
  (main.js:254784-254830, 467459-467495)."
  (:require [app.context-menu.views :as context-menu]
            [app.contextbar.state :as state]
            [board.contextbar.state.frame]
            [board.contextbar.views.controls :as c]
            [common.tooltip :refer [tooltip]]
            [red.content-size]
            [red.dom :as dom]
            [red.react :as react]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- popup-menu*
  "The menu box centred on its button, moved back inside the window (and
  right of the bar's start). Original: Eff."
  [{:keys [menu menu-style props]}]
  (let [bottom-placement? (< (:y (c/bar-pos)) 330)
        [offset set-offset] (react/use-state 0)
        el (react/use-ref nil)
        window-rect (<sub :red.content-size/window-rect)
        vk (:viewport-key props)
        min-x? (and vk (<sub :board.contextbar.state.frame/min-x-satisfied? vk))]
    (react/use-effect
     (fn []
       (when-let [node (.-current el)]
         (let [{:keys [x width]} (dom/bounding-rect node)
               left x
               right (+ x width)
               min-left (when min-x?
                          ;; The bar's frame (its class is a gensym starting "contextbar", Uff).
                          (some-> (.closest node "[class*='contextbar']") dom/bounding-rect :x (+ 84)))
               max-right (- (+ (:x window-rect) (:width window-rect)) 20)]
           (cond
             (and min-left (< left min-left)) (set-offset (- min-left left))
             (> right max-right) (set-offset (- max-right right)))))
       nil)
     #js [])
    [c/popover {:ref #(set! (.-current el) %)
                :class (cx (css :transform "translate(-50%)" "us-e8150d53") (css :z-index 800))
                :style (merge {:left (str "calc(50% + " offset "px)")
                               :bottom (when-not bottom-placement? 43)
                               :top (when bottom-placement? 43)}
                              menu-style)}
     [context-menu/context-menu* {:menu menu :props props}]
     [c/arrow {:pos (if bottom-placement? :top :bottom) :color "var(--us-bg-menu-elevated-78ed26b8)"
               :style {:left (str "calc(50% - " offset "px)")}}]]))

(defn- popup-menu
  "Original: Fff (without a menu mount point, Dff)."
  [props]
  [:f> popup-menu* props])

(defn option-menu
  "The ellipsis button (or `option-button-content`) toggling `menu`.
  Original: Jff."
  [{:keys [menu menu-style props option-button-props option-button-content popup-visible?-]}]
  (r/with-let [open? (or popup-visible?- (r/atom false))
               toggle (fn [^js e]
                        (.preventDefault e)
                        (c/toggle-on-click e open?
                                           :on-hide #(flow/dispatch ::state/set-overflow-menu nil)
                                           :on-show #(flow/dispatch ::state/set-overflow-menu menu)))]
    (let [shown? @open?
          button-props (merge {:on-click toggle :icon :ellipsis-1-20} option-button-props)]
      [:div {:class (css :position :relative :display :flex) :aria-label :overflow}
       [tooltip (when-not shown? {:tooltip "More" :shortcut ["Right-click"] :alignment :top :distance 15})
        (into [c/button button-props] option-button-content)]
       (when shown?
         [popup-menu {:menu menu :props props :menu-style menu-style}])])))
