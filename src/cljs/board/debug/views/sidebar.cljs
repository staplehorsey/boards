(ns board.debug.views.sidebar
  "The debug sidebar: a panel on the right of the page with the board's debugging tabs (Objects,
  Settings, Move, Multiplayer: board.debug.views.sidebar.*) and, below them, the Viewport section
  (where the pointer is, the zoom and the visible part of the board, and the switches that draw the
  snapping guides on the board, board.debug.views.overlay). For staff and developers only
  (debug.sidebar.state/debug?); the command \"Open debug sidebar\" (defmod-shift-f12) shows and
  hides it.
  Original: board.debug.views.sidebar (sidebar-content** Lph with its tab list, tab-content* F6,
  Mph: \"Boards Sidebar Debugger\" for a board and \"Debug Sidebar\" otherwise, Iph/yph: the Viewport
  section with its Alignment and Spacing snapping switches; main.js:324488-324600, 496441-496510)."
  (:require [board.debug.state :as state]
            [board.debug.views.sidebar.components :as c]
            [board.debug.views.sidebar.move :as move]
            [board.debug.views.sidebar.multiplayer :as multiplayer]
            [board.debug.views.sidebar.objects :as objects]
            [board.debug.views.sidebar.settings :as settings]
            [board.selection.state :as selection]
            [board.viewport.state :as viewport]
            [debug.sidebar.state :as sidebar]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private tabs
  "[key title view] of each tab, in the original's order."
  [[:selection "Objects" objects/objects-tab]
   [:settings "Settings" (fn [_vk] [settings/settings-tab])]
   [:move "Move" move/move-tab]
   [:multiplayer "Multiplayer" multiplayer/multiplayer-tab]])

(defn- fixed
  "A number as the original shows a coordinate."
  [n] (if (number? n) (str (/ (js/Math.round (* n 100)) 100)) "—"))

(defn- viewport-section
  "Original: yph with qph (the zoom's buttons)."
  [vk]
  (let [{px :x py :y} (<sub ::viewport/pointer-pos vk)
        zoom (<sub ::viewport/zoom vk)
        {:keys [x y width height]} (<sub ::viewport/visible-canvas-rect vk)]
    [c/section "Viewport"
     [:dl {:style {:margin 0 :display :grid :grid-template-columns "auto 1fr" :gap "2px 8px" :font-size "12px"}}
      [:dt "Pointer"] [:dd {:style {:margin 0}} (str (fixed px) ", " (fixed py))]
      [:dt "Zoom"] [:dd {:style {:margin 0}}
                    (str (fixed zoom) " (" (fixed (/ 100 zoom)) "%)")
                    [:div
                     [c/button {:title "Center selection"
                                :on-click #(when-let [b (flow/sub @flow/app-db ::selection/selected-objects-bounds vk)]
                                             (flow/dispatch ::viewport/center-rect vk b))}
                      "Center"]
                     [c/button {:title "Set zoom"
                                :on-click (fn []
                                            (when-let [text (js/prompt "Zoom level like 0.5 or 200%")]
                                              (let [[_ n percent] (re-matches #"\s*([^%\s]+)\s*(%)?\s*" text)
                                                    n (js/parseFloat n)]
                                                (when (and (not (js/isNaN n)) (pos? n))
                                                  (flow/dispatch ::viewport/update-zoom vk (if percent (/ 100 n) n))))))}
                      "Set"]
                     [c/button {:title "Zoom out" :on-click #(flow/dispatch ::viewport/zoom-out vk)} "−"]
                     [c/button {:title "Zoom in" :on-click #(flow/dispatch ::viewport/zoom-in vk)} "+"]]]
      [:dt "Visible"] [:dd {:style {:margin 0}} (str (fixed width) " x " (fixed height) " @ " (fixed x) ", " (fixed y))]]
     [c/checkbox {:title "Debug alignment snapping guides" :on? (<sub ::state/snapping-alignment?)
                  :on-change #(flow/dispatch ::state/set-snapping-alignment %)}
      "Alignment"]
     [c/checkbox {:title "Debug spacing snapping guides" :on? (<sub ::state/snapping-spacing?)
                  :on-change #(flow/dispatch ::state/set-snapping-spacing %)}
      "Spacing"]]))

(defn- tab-bar [current]
  [:div {:role :tablist :style {:display :flex :flex-wrap :wrap :gap "2px" :padding "6px 8px" :border-bottom (str "1px solid " c/border)}}
   (for [[k title] tabs]
     ^{:key k} [c/button {:active? (= k current) :on-click #(flow/dispatch ::sidebar/set-tab k)} title])])

(defn- header [vk]
  [:div {:style {:display :flex :align-items :center :padding "8px 12px" :border-bottom (str "1px solid " c/border)}}
   [:strong {:style {:flex 1}} (if vk "Boards Sidebar Debugger" "Debug Sidebar")]
   [c/button {:title "Close debug sidebar" :on-click #(flow/dispatch ::sidebar/close-sidebar)} "x"]])

(defn panel
  "The sidebar, on the right of the page while it is open (the page makes room for it)."
  []
  (when (and (<sub ::sidebar/debug?) (<sub ::sidebar/open?))
    (let [vk (<sub :board.viewport.state/focused-pane-viewport-key)
          current (<sub ::sidebar/tab)
          view (some (fn [[k _ v]] (when (= k current) v)) tabs)]
      [:aside {:role :complementary :aria-label "Debug sidebar" :data-wc "debug-sidebar"
               :style {:position :fixed :top 0 :right 0 :bottom 0 :width "400px" :z-index 1000 :display :flex :flex-direction :column
                       :background c/bg :color c/fg :border-left (str "1px solid " c/border) :font-size "13px" :line-height "18px"
                       :box-shadow "-2px 0 12px rgba(15,18,21,.08)"}}
       [header vk]
       (if vk
         [:<>
          [tab-bar current]
          [:div {:style {:flex 1 :overflow :auto}} (when view [view vk])]
          [viewport-section vk]]
         [:div {:style {:padding "12px" :color c/fg-subtle}} "Open a board to see its debugging tabs."])])))

(defn sidebar
  "Original: Mph, mounted by the pane layout."
  []
  [panel])
