(ns board.present.views
  "The controls shown over a presenting viewport, which fade out while the
  mouse rests: the slide bar (previous, \"N of M\", next), Stop presenting,
  Restart and full screen, with the arrow and escape keys. Also the outline
  of the view highlighted from the present panel. Original: Ych, Gch, Ich,
  Jch, Lch, Och, Qch, Tch, Vch, Zch, $ch and Ach (main.js:319190-319330,
  493557-493610)."
  (:require [app.pane.views :as pane-views]
            [board.actionbar.views :as actionbar]
            [board.present.primary.state :as primary]
            [board.present.state :as present]
            [board.viewport.main.state :as main]
            [board.viewport.state :as viewport]
            [common.hover :refer [hoverable]]
            [reagent.core :as r]
            [red.keyboard.views :as kb]
            [red.platform :as platform]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private margin-var
  "The CSS variable holding the controls' distance from the viewport edge.
  Original: Bch (a gensym)."
  "margin88")

(def ^:private margin (str "var(--" margin-var ")"))

(defn- chrome
  "Covers the viewport with `children`, shown while the mouse moves over it
  and for a second after (two at first), and while hovered. Original: Ych."
  [{:keys [margin ref-]} & children]
  (r/with-let [visible? (r/atom true)
               hover? (r/atom false)
               hide-later (fn [ms] (js/setTimeout #(when-not @hover? (reset! visible? false)) ms))
               timer (atom (hide-later 2000))
               target (or (some-> ref- deref) js/window)
               on-move (fn []
                         (when-not @visible? (reset! visible? true))
                         (some-> @timer js/clearTimeout)
                         (reset! timer (hide-later 1000)))
               on-leave (fn []
                          (reset! visible? false)
                          (some-> @timer js/clearTimeout))
               _ (.addEventListener target "mousemove" on-move)
               _ (.addEventListener target "mouseleave" on-leave)]
    [hoverable {:hover- hover?}
     [:div {:class (cx (css :position :absolute :top 0 :left 0)
                       (css :width "100%" "us-4f9e728c")
                       (css :height "100%" "us-4275dd15")
                       (if @visible? (css :opacity 1) (css :opacity 0))
                       (css :transition "opacity .2s")
                       (css :pointer-events :none))
            :style {(str "--" margin-var) (str margin "px")}}
      (into [:div {:class (css :pointer-events :all)}] children)]]
    (finally
      (some-> @timer js/clearTimeout)
      (.removeEventListener target "mousemove" on-move)
      (.removeEventListener target "mouseleave" on-leave))))

(defn- slide-bar
  "Previous, \"N of M\" and Next. Original: Gch."
  [vk]
  (let [n (<sub ::present/current-slide-number vk)
        total (<sub ::present/slide-count vk)]
    [:f> actionbar/action-bar {:class (css :justify-content :center) :style {:bottom margin} :viewport-key vk}
     [actionbar/group {:class (css :margin-right 0)}
      [actionbar/action-button {:tooltip "Previous" :sprite-icon :chevron-left-20 :tracking-name :present-prev
                                :left? true :disabled? (or (= n 1) (zero? total))
                                :on-click #(flow/dispatch ::present/update-current-slide vk -1)}]
      [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 500
                             :line-height 1 "us-4dbaa50b")
                        (css :align-self :stretch :display :flex :align-items :center :padding-inline "20px"
                             :pointer-events :auto :color (v :fg-subtler))
                        (css :border-left-color (v :bg-canvas) :border-left-width "1px"
                             :border-left-style :solid))}
       (if (zero? total) "No slides" (str n " of " total))]
      [actionbar/action-button {:tooltip "Next" :sprite-icon :chevron-right-20 :tracking-name :present-next
                                :right? true :disabled? (or (= n total) (zero? total))
                                :on-click #(flow/dispatch ::present/update-current-slide vk 1)}]]]))

(defn- stop-button
  "The X at the top right. Original: Ich."
  []
  [:button {:type :button
            :class (cx (css :cursor :pointer :color "oklch(74% .024853 248)")
                       [(css "@media (hover:hover) &:hover" {:color "oklch(62% .028346 248)"})]
                       (css :position :absolute :top "20px" :right "30px" :background-color "#0000"
                            :border-style :none :padding 0)
                       (when platform/desktop-app? (css :-webkit-app-region :no-drag)))
            :on-click #(flow/dispatch-sync ::primary/stop-presenting)}
   [:svg {:width 44 :height 44 :fill :none :stroke "currentColor" :stroke-width 2 :stroke-linecap :round}
    [:path {:d "M34 10C23.8464 20.1536 20.1536 23.8464 10 34"}]
    [:path {:d "M10 10C20.1536 20.1536 23.8464 23.8464 34 34"}]]
   [:span {:class "us-28e93414"} "Stop presenting"]])

(defn- keys*
  "Arrows change slide; escape stops (in the main viewport, modally).
  Original: Jch."
  [vk]
  (let [primary? (:primary? vk)
        none? (zero? (<sub ::present/slide-count vk))]
    [kb/bindings {"left" (fn [] (when-not none? (flow/dispatch ::present/update-current-slide vk -1)) true)
                  "right" (fn [] (when-not none? (flow/dispatch ::present/update-current-slide vk 1)) true)
                  "esc" (when primary? #(flow/dispatch-sync ::primary/stop-presenting))}
     :modal? primary?]))

(defn- fullscreen-button
  "Original: Lch."
  [on-click]
  [actionbar/action-button {:tooltip "Full screen" :tooltip-alignment :top-left :sprite-icon :actionbar-focus-mode-20
                            :tracking-name :present-fullscreen :left? true :right? true :on-click on-click}])

(defn- exit-fullscreen-button
  "Original: Och."
  [on-click]
  [actionbar/action-button {:tooltip "Exit full screen" :tooltip-alignment :top-left
                            :sprite-icon :fullscreen-close-24 :tracking-name :present-fullscreen-exit
                            :left? true :right? true :on-click on-click}])

(defn- restart
  "Original: Qch."
  [vk]
  (let [n (<sub ::present/current-slide-number vk)]
    [:f> actionbar/action-bar {:class (css :right :auto) :style {:bottom margin :left margin} :viewport-key vk}
     [actionbar/group {:class (css :margin-left 0)}
      [actionbar/action-button {:tooltip "Restart" :tooltip-alignment :top-right :sprite-icon :reset-20
                                :tracking-name :present-reset :left? true :right? true
                                :on-click #(flow/dispatch-sync ::present/go-to-first-slide vk)
                                :disabled? (= n 1)}]]]))

(defn- fullscreen
  "Original: Tch."
  [{:keys [on-enter on-exit viewport-key]}]
  (when (<sub ::present/fullscreen-supported?)
    [:f> actionbar/action-bar {:style {:bottom margin :right margin} :viewport-key viewport-key}
     [actionbar/group {:class (css :margin-right 0)}
      (if @present/fullscreen?
        [exit-fullscreen-button on-exit]
        [fullscreen-button on-enter])]]))

(defn- refit-on-resize
  "Fits the slide again once the window stops resizing. Original: Vch."
  [vk]
  (r/with-let [on-resize #(flow/debounce-dispatch! 100 ::present/navigate-to-current-slide vk)
               _ (.addEventListener js/window "resize" on-resize)]
    nil
    (finally (.removeEventListener js/window "resize" on-resize))))

(defn- presenting-ui
  "Fits the current slide whenever it, the zoom or the viewport size
  changes. Original: Zch."
  [vk]
  (let [slide-id (<sub ::present/current-slide-id vk)
        r (:rect (<sub ::present/view vk slide-id))
        zoom (<sub ::viewport/zoom vk)
        size (<sub ::viewport/viewport-size vk)
        deps (react/use-ref nil)]
    ;; Like the original's effect, deps compare by value.
    (react/use-effect (fn []
                        (let [now [r vk zoom size]]
                          (when-not (= now (.-current deps))
                            (set! (.-current deps) now)
                            (when r (flow/dispatch-sync ::viewport/zoom-to-rect vk r :no-pad? @present/fullscreen?))))
                        nil)
                      nil)
    [chrome {:margin 40}
     [refit-on-resize vk]
     [slide-bar vk]
     [stop-button]
     [restart vk]
     [fullscreen {:on-enter #(flow/dispatch-sync ::primary/enter-fullscreen)
                  :on-exit #(flow/dispatch-sync ::primary/exit-fullscreen)
                  :viewport-key vk}]
     [keys* vk]]))

(defn- presenting-ui-in-active-pane
  [vk]
  (let [pane (:pane (react/use-context pane-views/pane-context))]
    (when-not (false? (:active? pane))
      [:f> presenting-ui vk])))

(defn presenting
  "The controls, in the active pane. Original: $ch."
  [vk]
  [:f> presenting-ui-in-active-pane vk])

(defn- highlight-rect
  "Original: mch."
  [r]
  (let [zoom (<sub ::viewport/zoom (<sub ::main/selected-file-viewport-key))]
    [:rect (assoc r :fill :none :stroke "oklch(67% 0.184343 301)" :stroke-width (* 2 zoom)
                  :stroke-linecap :round :stroke-linejoin :round)]))

(defn highlight
  "The outline of the view hovered in the present panel. Original: Ach, zch."
  []
  (when-let [r (<sub ::primary/highlighted-rect)]
    [highlight-rect r]))
