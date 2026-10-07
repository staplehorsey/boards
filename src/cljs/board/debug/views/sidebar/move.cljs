(ns board.debug.views.sidebar.move
  "The debug sidebar's Move tab: simulating other people moving objects, to see how a crowd's moves
  look and what they cost. \"Move N objs (M / user) Go\" splits N objects of the board among users of
  M objects each, who move them (Reset takes them away); Animate moves them about by the clock; and
  the movements in progress can be looked at as data.
  Original: board.debug.views.sidebar.move (Nqh with Lqh: Simulate, Animate, Go and Reset; Mqh: the
  movements; Iqh: \"Simulating %d users moving %d objects\"; main.js:325010-325116)."
  (:require [board.debug.state.fake :as fake]
            [board.debug.views.sidebar.components :as c]
            [board.multiplayer.state :as mp]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- simulate [file-id]
  (r/with-let [n-objs (r/atom 10)
               per-user (r/atom 5)]
    (let [{:keys [users objects]} (<sub ::fake/counts file-id)
          animating? (<sub ::fake/animating? file-id)]
      [c/section "Simulate"
       [:div (str "Simulating " users " users moving " objects " objects")]
       [c/checkbox {:on? animating? :on-change #(flow/dispatch ::fake/toggle-animation file-id %)} "Animate"]
       [:div {:style {:margin-top "6px"}}
        "Move" [c/number-box n-objs] "objs (" [c/number-box per-user] "/ user)"
        [c/button {:on-click #(flow/dispatch ::fake/add-fake-movements file-id @n-objs @per-user)} "Go"]
        [c/button {:on-click #(flow/dispatch ::fake/clear-fake-movements file-id)} "Reset"]]])))

(defn- movements [file-id]
  (let [users (<sub ::mp/file-users file-id)
        moving (into {} (keep (fn [[connection {:keys [moving user-id]}]] (when moving [(str user-id) moving]))) users)]
    [c/section "Movements"
     [c/data-viewer "Movements (collapse if animating)" moving {}]]))

(defn move-tab
  "The tab for board viewport `vk`. Original: Nqh."
  [{:keys [file-id]}]
  [:div [simulate file-id] [movements file-id]])
