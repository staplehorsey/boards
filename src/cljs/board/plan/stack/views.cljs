(ns board.plan.stack.views
  "The stack panel: a sidebar listing every card of a stack, with a plus
  button to add one. Original: the stack sidebar (Jqf). The markup follows
  the original's. A card of the list moves like any card (a move of the
  selection, NOf): over the board it leaves the stack, over the list it takes a
  slot; the original's sidebar has no filter of its own (the bar's Filter
  selection works on the cards as on any objects)."
  (:require [board.comment.state]
            [board.plan.note.object :as note-object]
            [board.plan.note.state]
            [board.plan.stack.object :as object]
            [board.plan.stack.panel-state :as state]
            [board.plan.stack.state :as stack-state]
            [board.selection.state]
            [board.selection.views.multiselect :as multiselect]
            [board.plan.task.object :as task]
            [board.plan.task.state]
            [common.icon :as icon]
            [file.model :as file]
            [items.state]
            [theme.model]
            [theme.model.token :as token]
            [theme.state]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private list-id ":board.plan.stack.sidebar.views.content/cards")

(def ^:private bell-path
  "M4.867 12.844c.267.638.652 1.167 1.115 1.535.462.369.987.562 1.522.562.534 0 1.06-.193 1.522-.562.463-.368.847-.897 1.115-1.535M1.447 11.06a.743.743 0 0 0-.122.774.7.7 0 0 0 .255.312.68.68 0 0 0 .378.117h11.09c.134 0 .266-.04.378-.117a.7.7 0 0 0 .256-.311.74.74 0 0 0-.121-.774c-.922-.986-1.9-1.494-1.9-5.265 0-1.334-.437-2.614-1.217-3.557S8.606.766 7.503.766s-2.16.53-2.94 1.473-1.219 2.223-1.219 3.557c0 3.771-.978 4.28-1.897 5.264")

(def ^:private avatar-path
  "m15.046 15.206-.638-1.117a2.72 2.72 0 0 0-2.36-1.37h-3.88c-1.088 0-2.07.648-2.5 1.648l-.46 1.074m0 0A7.22 7.22 0 0 0 10 17.25a7.23 7.23 0 0 0 5.046-2.044 7.25 7.25 0 1 0-9.838.235Zm6.863-7.254a2.071 2.071 0 1 1-4.142 0 2.071 2.071 0 0 1 4.142 0Z")

(defn- press-card!
  "A press on a card of the list: released where it was pressed it opens the
  card's page; moved on, it moves the card (set-note-sidebar-rect keeps where
  the card and the list are, for the move). Original: the child's handlers (NOf)."
  [vk card ^js e]
  (when (zero? (.-button e))
    (.preventDefault e)
    (let [^js r (.getBoundingClientRect (.-currentTarget e))
          ^js list (.getElementById js/document list-id)
          ^js lr (.getBoundingClientRect list)
          move (fn [^js ev] (reset! stack-state/list-pointer {:x (.-clientX ev) :y (.-clientY ev)}))
          up (fn up [_] (.removeEventListener js/window "mousemove" move) (.removeEventListener js/window "mouseup" up))]
      (reset! stack-state/list-pointer {:x (.-clientX e) :y (.-clientY e)})
      (.addEventListener js/window "mousemove" move)
      (.addEventListener js/window "mouseup" up)
      (flow/dispatch-sync :board.selection.state/select-object vk card)
      (flow/dispatch-sync ::stack-state/set-note-sidebar-rect
                          {:card-id (:item-id card) :mini {:x (.-left r) :y (.-top r)} :start {:x (.-clientX e) :y (.-clientY e)}
                           :list {:left (.-left lr) :top (.-top lr) :scroll (.-scrollTop list)}})
      (multiselect/start-move! vk e :did-not-move (fn [db]
                                                    (-> (stack-state/clear-note-sidebar db)
                                                        (flow/dispatch-next :board.plan.task.state/open-page (get-in card [:data :task-ref :item-id]))))))))

(defn- slot
  "Where the card being carried would go in the list."
  []
  [:div {:class "us-2f32db7d us-b345376e"}
   [:div {:class "us-4bff2973"}
    [:svg {:class "us-2f32db7d us-92cab5c4 us-697757cf" :width 320 :height 48}
     [:rect {:x 0 :y 0 :rx 2 :ry 2 :width 320 :height 48 :fill "oklch(96% 0.00537 248)"}]]]])

(defn- mini-card
  "A 320x48 card of the list. Original: the sidebar's child renderer."
  [vk card theme]
  (let [color (task/card-color card)
        bg (theme.model/csscol (theme.model/resolve-theme theme) color)
        id (str (:item-id card))
        title (or (get-in card [:data :task-ref :title]) "")]
    [:div {:class "us-2f32db7d us-b345376e"}
     [:div {:class "us-4bff2973"}
      [:svg {:id (str ":board.plan.stack.sidebar.views.children/child-" id)
             :class "us-2f32db7d us-92cab5c4 us-697757cf us-bcc49d81" :width 320 :height 48
             :on-mouse-down #(press-card! vk card %)}
       [:g {:cursor "pointer"}
        [:rect {:x 0 :y 0 :rx 3 :ry 3 :width 320 :height 48 :stroke "rgba(0,0,0,0)" :fill bg}]
        [:clipPath {:id (str "clip-path-" id)} [:rect {:x 1 :y 1 :width 318 :height 46 :rx 3 :ry 3}]]
        [:g {:clip-path (str "url(#clip-path-" id ")")}
         [:text {:fill "#FFFFFF"}
          [:tspan {:x 8 :y 18.5 :font-family "Dinsical, system-ui, sans-serif" :font-size 15
                   :font-style "normal" :font-weight "normal"} title]]
         [:linearGradient {:id (str "overflow-mask-" id) :gradientUnits "userSpaceOnUse" :x1 292 :x2 320 :y1 0 :y2 0}
          [:stop {:offset 0 :stop-opacity 0.1 :stop-color bg}]
          [:stop {:offset 0.5 :stop-opacity 0.75 :stop-color bg}]
          [:stop {:offset 0.75 :stop-opacity 1 :stop-color bg}]]
         [:rect {:x 292 :y 0 :width 28 :height 48 :rx 3 :ry 3 :fill (str "url(#overflow-mask-" id ")")}]]
        [:clipPath {:id (str id "-clip")} [:rect {:x 7 :y 24 :width 312 :height 23 :rx 3 :ry 3}]]
        [:g {:clip-path (str "url(#" id "-clip)")}
         [:g
          [:rect {:height 21 :width 19 :x 6 :y 25 :fill-opacity 0}]
          [:g {:transform "translate(8 27)"}
           [:path {:d bell-path :stroke-width 1.5 :fill "none" :stroke "rgba(255,255,255,0.8)"}]]]
         [:defs [:linearGradient {:id (str "fade-" id)}
                 [:stop {:offset "0%" :stop-opacity 0 :stop-color bg}]
                 [:stop {:offset "100%" :stop-opacity 1 :stop-color bg}]]]
         [:rect {:x 312 :y 24 :width 8 :height 24 :rx 3 :ry 3 :fill (str "url(#fade-" id ")")}]]
        [:g
         [:defs [:linearGradient {:id (str "mask-" id) :gradientUnits "userSpaceOnUse" :x1 282 :x2 320 :y1 3 :y2 3}
                 [:stop {:offset 0 :stop-color "rgba(41,135,215,0)"}]
                 [:stop {:offset 0.3 :stop-color bg}]]]
         [:rect {:x 282 :y 3 :height 20 :width 38 :fill (str "url(#mask-" id ")")}]
         [:path {:transform "translate(297 3)" :d avatar-path :fill "none" :stroke-width 1.5 :stroke "rgba(255,255,255,0.8)"}]]]]]]))

(defn- mini-note
  "A 320x48 note of the list: the tile in the note's color with its title.
  Clicking it opens the note. The sidebar's version of the note renderer."
  [vk note theme]
  (let [id (str (:item-id note))
        color (note-object/color note)
        bg (token/token->csscol :card-bg color theme :light)
        text (token/token->csscol :card-text color theme :light)
        title (note-object/title-of note)]
    [:div {:class "us-2f32db7d us-b345376e" :data-wc "stack-panel-note"}
     [:div {:class "us-4bff2973"}
      [:svg {:id (str ":board.plan.stack.sidebar.views.children/child-" id)
             :class "us-2f32db7d us-92cab5c4 us-697757cf us-bcc49d81" :width 320 :height 48
             :on-click #(flow/dispatch :board.plan.note.state/open-note-modal vk (:item-id note))}
       [:g {:cursor "pointer"}
        [:rect {:x 0 :y 0 :rx 3 :ry 3 :width 320 :height 48 :stroke "rgba(0,0,0,0)" :fill bg}]
        [:clipPath {:id (str "clip-path-" id)} [:rect {:x 1 :y 1 :width 318 :height 46 :rx 3 :ry 3}]]
        [:g {:clip-path (str "url(#clip-path-" id ")")}
         [:text {:fill text}
          [:tspan {:x 8 :y 18.5 :font-family "Dinsical, system-ui, sans-serif" :font-size 15
                   :font-style "normal" :font-weight "normal"} title]]]]]]]))

(defn panel [vk]
  (when-let [{:keys [stack-id]} (<sub ::state/panel)]
    (let [board-id (:file-id vk)
          board (<sub :items.state/item board-id)
          container-id (file/task-container-id board)
          stack (<sub :board.comment.state/object board-id stack-id)
          cards (<sub ::state/panel-cards board-id stack-id container-id)
          theme (<sub :theme.state/theme board-id)
          capacity (:capacity (object/grid stack))
          {card-id :card-id drag-slot :slot} (<sub ::stack-state/card-drag)
          dragged (when card-id (some #(when (= card-id (:item-id %)) %) cards))
          over-list? (and dragged (:sidebar? drag-slot) (= stack-id (:stack-id drag-slot)))
          {:keys [mini start]} (<sub ::stack-state/note-sidebar)
          pointer @stack-state/list-pointer
          ;; The card being carried leaves its place; a slot opens where it would go.
          shown (let [others (vec (remove #(= card-id (:item-id %)) cards))]
                  (if over-list?
                    (let [i (min (or (:index drag-slot) 0) (count others))]
                      (vec (concat (take i others) [::slot] (drop i others))))
                    others))
          title (->> (get-in stack [:data :content]) vals (mapcat :content) (filter string?) (apply str))]
      (when stack
        [:div {:data-wc "stack-panel" :on-mouse-down #(.stopPropagation %)
               :class "us-f24a24a4 us-30851407 us-7c7ae000 us-4bff2973 us-98a4f358 us-75646d2a us-601513f5 us-f9dcf407 us-14d2eb58"
               :style {:position "absolute" :top 0 :right 0 :bottom 0 :width 360 :z-index 20
                       :display "flex" :flex-direction "column" :box-sizing "border-box"
                       :background "var(--us-bg-panel-de7da6f4, #FFFFFF)"}}
         [:div {:style {:display "flex" :align-items "center" :gap 8 :height 50 :padding "0 20px" :flex "none" :box-sizing "border-box"}
                 :class "us-b6ea6f53 us-4286499f us-095ad1d2 us-18c54492 us-aa1d5354 us-0e0f8739 us-4b87eabf us-70d97f88 us-81ad7a0e us-c780cd37"}
          [:svg {:width 32 :height 32 :class "us-93e3e0df us-0b7889c4 us-b5e6c189 us-697757cf"
                 :on-click #(flow/dispatch :board.plan.stack.state/add-button-clicked vk stack-id)
                 :style {:cursor "pointer" :border "1px solid rgba(41, 55, 68, 0.1)" :border-radius 16
                         :background "var(--us-bg-panel-de7da6f4)" :box-shadow "rgba(0, 0, 0, 0.05) 0px 2px 6px"}}
           [:line {:x1 10 :y1 16 :x2 22 :y2 16 :stroke "oklch(47% 0.032202 248)" :stroke-width 2 :stroke-linecap "round"}]
           [:line {:x1 16 :y1 10 :x2 16 :y2 22 :stroke "oklch(47% 0.032202 248)" :stroke-width 2 :stroke-linecap "round"}]]
          [:div {:style {:flex 1 :height 36 :font-size 16 :max-width 256 :text-align "left" :line-height "36px"
                         :overflow "hidden" :white-space "nowrap" :color "oklch(0.33 0.029558 248)"
                         :font-family "Dinsical, system-ui, sans-serif"}} title]
          [:button {:type "button" :aria-label "Close" :class "us-e1709979 us-3c0157b7 us-41de6933 us-2ec2a2d0"
                    :on-click #(flow/dispatch ::state/close-panel)}
           [:div {:class "us-095ad1d2 us-53606eab us-18c54492"} [icon/icon {:icon :close-20}]]]]
         [:div {:class "us-687a0a88 us-b6ff8334 us-4286499f us-4bff2973"}
          [:div {:id list-id
                 :class "us-2f32db7d us-29a0b051 us-2c0f3c06 us-a7b331c0 us-44a0e978 us-cd0981a4 us-1f455b90 us-98a4f358"
                 :style {:width 360 :padding "23px 0 0" :box-sizing "border-box" :overflow "auto" :flex 1}}
           (for [[i card] (map-indexed vector shown)]
             ^{:key (if (= ::slot card) "slot" (:item-id card))}
             [:<>
              (when (and (= i capacity) (pos? i))
                [:div {:style {:height 4 :background "rgba(15,23,31,0.06)"}}])
              (cond
                (= ::slot card) [slot]
                (= :note (get-in card [:data :object-type])) [mini-note vk card theme]
                :else [mini-card vk card theme])])]]
         ;; The card being carried over the list follows the pointer.
         (when (and over-list? pointer mini start)
           [:div {:style {:position "fixed" :left (- (+ (:x mini) (- (:x pointer) (:x start))) 20)
                          :top (- (+ (:y mini) (- (:y pointer) (:y start))) 4)
                          :width 360 :height 48 :pointer-events "none" :z-index 50 :opacity 0.95}}
            [mini-card vk dragged theme]])]))))
