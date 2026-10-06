(ns board.contextbar.views.assignee
  "The assignee button of a card's bar: the people it is assigned to (or an
  avatar to click), opening a list of the workspace's people to pick from,
  with a field to search them. Original: cCh with X1g, U1g, R1g and O1g
  (main.js:331091, 314397, 314245-314290).
  The people are the item's mention suggestions (our server's
  `items.list-mention-suggestions`); without a server there are none and the
  list says \"No Results\", as the reference's does offline."
  (:require [board.contextbar.views.controls :as c :refer [button]]
            [clojure.string :as str]
            [common.avatar :as avatar]
            [board.contextbar.state.select-user :as select-user]
            [items.state.mention-suggestions :as suggestions]
            [account.avatar.state]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- person-row
  "A person of the list: avatar, name and email. Original: O1g."
  [{:keys [user-id name email] :as person} selected? on-pick on-mark]
  (let [av (or (<sub :account.avatar.state/user-avatar user-id) {:user-id user-id :name name})]
    [:div {:class (str "us-095ad1d2 us-18c54492 us-aa0a7021 us-089367ae us-571392bc us-3cab86ec us-4bff2973 us-92b10485"
                       (when selected? " us-d00809d2 us-fdccc077"))
           :on-click #(on-pick person)
           :on-mouse-move on-mark}
     [:div {:class "us-095ad1d2 us-18c54492"}
      [avatar/avatar {:avatar av :size 32 :class "us-d8a316bb us-670fd9d6"}]]
     [:div {:class "us-095ad1d2 us-1c68eee1 us-53606eab us-4d52580f us-3820f950 us-4c8942f4"}
      [:div {:class "us-3cab86ec us-14d2eb58 us-55dfc0f6 us-af45ab3d us-bf33847e us-2a3ff241"} (or (not-empty name) email)]
      (when (and (not-empty name) (not-empty email))
        [:div {:class "us-41c86ec1 us-14d2eb58 us-55dfc0f6 us-af45ab3d us-71e95ca8 us-2a3ff241"} email])]]))

(defn- picker
  "The popover: title, search field and the list. Enter picks the marked person,
  the arrows mark another, Escape clears the text, then closes. Original: R1g
  with U1g."
  [{:keys [board-id title on-pick on-close below?]}]
  (r/with-let [focused (atom nil)]
    (let [list (<sub ::select-user/people board-id)
          text (<sub ::select-user/search-text)
          marked (<sub ::select-user/selected-idx)
          loaded? (<sub ::suggestions/loaded? board-id)
          pick (fn [person] (on-close) (on-pick (:user-id person)))]
      [c/popover {:arrow-pos (if below? :top :bottom)
                  :class (str (if below? "us-bc7feefa" "us-edfd5303") " us-307e03a4 us-e8150d53")
                  :size :medium}
       [:div {:class "us-bcdc381a us-71ff7a8b us-41c86ec1 us-6af6dbd8"}
        [:div {:class "us-1c68eee1 us-71e95ca8 us-ea1852eb"} title]
        [:div {:class "us-8a0c13ce us-4becb36e"}
         [:input {:class "us-bfb801ec us-37610ffd us-3b44b172 us-085988c6 us-a271d76a us-4286499f us-f3f0dff6"
                  :placeholder "Search people…" :spell-check false :auto-correct "off" :data-fancy-input true
                  :value text
                  :ref (fn [el] (when (and el (not= el @focused))
                                  (reset! focused el)
                                  (js/setTimeout #(.focus el))))
                  :on-change #(flow/dispatch ::select-user/set-search-text (.. ^js % -target -value) board-id)
                  :on-key-down (fn [^js e]
                                 (.stopPropagation e)
                                 (case (.-key e)
                                   "Escape" (do (.preventDefault e)
                                                (if (= "" text) (on-close) (flow/dispatch ::select-user/reset-state board-id)))
                                   "ArrowUp" (do (.preventDefault e) (flow/dispatch ::select-user/update-selected-idx board-id {:delta -1}))
                                   "ArrowDown" (do (.preventDefault e) (flow/dispatch ::select-user/update-selected-idx board-id {:delta 1}))
                                   "Enter" (when-let [p (<sub ::select-user/selected-member board-id)] (pick p))
                                   nil))}]]
        (when loaded?
          (if (empty? list)
            [:div {:class "us-b450bb35 us-c1835335 us-29df94a6"} "No Results"]
            [:div {:class "us-14d2eb58"}
             [:div {:class "us-4d328633 us-0e160099 us-35c5e6ca us-91cf1cfb" :style {:max-height (* 48 4.5)}}
              (for [[i p] (map-indexed vector list)]
                ^{:key (:user-id p)}
                [person-row p (= i marked) pick #(flow/dispatch ::select-user/update-selected-idx board-id {:idx i})])]]))]])))

(defn- assignee-button*
  [{:keys [board-id assigned on-assign]}]
  (r/with-let [open? (r/atom false)
               root (atom nil)
               close! (fn [] (reset! open? false))
               listener (fn [^js e]
                          (when (and @open? @root (not (.contains @root (.-target e)))) (close!)))
               _ (js/document.addEventListener "mousedown" listener true)]
    (let [shown (vec (take 3 assigned))
          below? (< (:y (c/bar-pos)) 270)]
      [:div {:class "us-4bff2973" :ref #(reset! root %)}
       [button {:icon (when-not (seq assigned) :avatar-outline-20) :with-subopts? true :active? false
                :raw-contents? (boolean (seq assigned))
                :on-click (fn [^js e]
                            (.stopPropagation e)
                            (if @open?
                              (close!)
                              (do (flow/dispatch ::select-user/reset-state board-id)
                                  (reset! open? true))))}
        (for [user-id shown]
          ^{:key user-id}
          [avatar/avatar {:avatar (or (<sub :account.avatar.state/user-avatar user-id) {:user-id user-id}) :size 22}])]
       (when (seq assigned)
         [button {:icon :search-clear-20 :tooltip (if (< 1 (count assigned)) "Unassign all" "Unassign")
                  :on-click #(on-assign nil)}])
       (when @open?
         [picker {:board-id board-id :title "Assigned to:" :on-pick on-assign :on-close close! :below? below?}])])
    (finally (js/document.removeEventListener "mousedown" listener true))))

(defn assignee-button
  "The assignee button for the cards of board `board-id`; `assigned` is the
  user ids they are assigned to, `on-assign` takes a user id (nil: unassign
  them all)."
  [props]
  [:f> assignee-button* props])
