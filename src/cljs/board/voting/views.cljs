(ns board.voting.views
  "The panel that starts a voting session. Original: E2h (main.js:343616).
  The session's bar and the vote bubbles are board.voting.session."
  (:require [board.voting.state :as state]
            [common.icon :as icon]
            [uni.flow :as flow :refer [<sub]]))

(defn- selected?
  "Whether choice `c` is lit when `n` votes per person are chosen: the counts
  up to `n`; unlimited only when chosen."
  [c n]
  (if (nil? c) (nil? n) (and (some? n) (<= c n))))

(defn start-panel
  [_vk]
  (when (<sub ::state/start-panel-open?)
    (let [n (<sub ::state/votes-per-person)]
      [:div {:id "board-voting-views-start"
             :class "us-b714648c us-cb9d2777 us-795f0aa8 us-29a0b051 us-b2b71049 us-79264fd7 us-57320e29 us-ee7f8558 us-41c86ec1 us-6af6dbd8 us-601513f5 us-3ae5d4d7 us-6dcb5fee us-bf33847e us-c54f19f1"
             :style {"--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)" "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"}
             :on-mouse-down #(.stopPropagation %)}
       [:div {:class "us-095ad1d2 us-18c54492 us-1225fd4c us-3075fed7 us-81ad7a0e us-c780cd37"}
        [icon/icon {:icon :thumbs-up-20 :color "var(--us-fg-base-elevated-88b39708)"}]
        [:div {:class "us-687a0a88 us-50f3b5eb us-3cab86ec us-f2296eef"} "Voting"]
        [:button {:aria-label "Close" :type "button" :class "us-006e5e67 us-8ef96408 us-faac27e1"
                  :on-click #(flow/dispatch ::state/close-start-panel)}
         [:div {:class "us-095ad1d2 us-53606eab us-18c54492"} [icon/icon {:icon :close-20}]]]]
       [:div {:class "us-095ad1d2 us-f00e74e5 us-4c8942f4"}
        [:div
         [:div
          [:div {:class "us-1ef2ee44 us-6fad4030 us-b450bb35"} "Number of votes per person"]
          [:div {:class "us-095ad1d2 us-34abd5e5 us-cd58744c us-5fdb58e1 us-3cab86ec us-65cc9983 us-14d2eb58 us-089367ae"}
           (for [c state/counts
                 :let [on? (selected? c n)]]
             ^{:key (str c)}
             [:div {:style {:flex-grow 1 :text-align "center"
                            :color (if on? "var(--us-fg-on-color-31249f46)" "var(--us-fg-subtler-elevated-3c229205)")
                            :background-color (if on? "var(--us-bg-count-selected-971616c8)" "var(--us-bg-count-rest-374a53fc)")}
                    :on-click #(flow/dispatch ::state/set-votes-per-person c)}
              (or c "∞")])]
          [:button {:class "us-14519753 us-9994fe72 us-4286499f us-045f47db" :type "button"
                    :on-click #(flow/dispatch ::state/start-voting)} "Start voting"]
          [:div {:class "us-f3b60761 us-013d0d63"}
           "Only people who have edit access to the board can vote. The voting session will be active until you end it. You can only see your own votes until the session ends."]]]]])))
