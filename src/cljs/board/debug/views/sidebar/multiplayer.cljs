(ns board.debug.views.sidebar.multiplayer
  "The debug sidebar's Multiplayer tab: who is on the board (the people there, with where their
  pointers are) and fake pointers, to see how a pointer looks and behaves without anyone being
  there. \"Add fake MP pointer\" puts one near the middle of the view, \"Remove fake MP pointer\" takes
  the last away.
  Original: board.debug.views.sidebar.multiplayer (crh: the tab with its Realtime, Subscribers,
  Websockets and Pointers parts; Oqh and Pqh: add-fake-cursor and remove-fake-cursor; the fake
  pointers are set in the presence; main.js:325244-325400)."
  (:require [board.debug.state.fake :as fake]
            [board.debug.views.sidebar.components :as c]
            [board.multiplayer.state :as mp]
            [board.viewport.state :as viewport]
            [uni.flow :as flow :refer [<sub]]))

(defn- person [[connection {:keys [name color pos user-id]}]]
  [:div {:style {:display :flex :align-items :center :gap "6px" :padding "2px 0"}}
   [:span {:style {:width "10px" :height "10px" :border-radius "50%" :background color :flex-shrink 0}}]
   [:span (or name (str user-id))]
   [:span {:style {:color c/fg-subtle :font-size "11px"}}
    (if pos (str (js/Math.round (:x pos)) ", " (js/Math.round (:y pos))) "no pointer")]
   [:span {:style {:color c/fg-subtle :font-size "10px" :font-family "monospace"}} (str connection)]])

(defn multiplayer-tab
  "The tab for board viewport `vk`. Original: crh."
  [{:keys [file-id] :as vk}]
  (let [users (<sub ::mp/file-users file-id)
        pointers (filter (comp :pos val) users)
        n-fake (<sub ::fake/fake-pointer-count file-id)
        center (<sub ::viewport/visible-canvas-center vk)]
    [:div
     [c/section (str "Subscribers (" (count users) ")")
      (if (seq users) (for [u users] ^{:key (key u)} [person u]) [:div {:style {:color c/fg-subtle}} "Nobody else is here"])]
     [c/section (str "Pointers (" (count pointers) ")")
      (for [u pointers] ^{:key (key u)} [person u])
      [:div {:style {:margin-top "6px"}}
       [c/button {:on-click #(flow/dispatch ::fake/add-fake-pointer file-id
                                            {:x (+ (:x center) (- (rand-int 200) 100)) :y (+ (:y center) (- (rand-int 200) 100))})}
        "Add fake MP pointer"]
       [c/button {:disabled? (zero? n-fake) :on-click #(flow/dispatch ::fake/remove-fake-pointer file-id)}
        "Remove fake MP pointer"]]]]))
