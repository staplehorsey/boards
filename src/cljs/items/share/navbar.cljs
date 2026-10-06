(ns items.share.navbar
  "The navbar's list of what is shared with the user (server mode)."
  (:require [clojure.string :as str]
            [common.icon :refer [icon]]
            [items.share.state :as state]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))


(defn shared-with-me
  "Boards and folders shared with the user from other workspaces, opened with
  their share link (?item=). Nothing when there are none."
  [& {:keys [except]}]
  (r/with-let [_ (flow/dispatch ::state/load-shared-with-me)]
    (let [shared (remove #(= except (:item-id %)) (<sub ::state/shared-with-me))]
      (when (seq shared)
        [:div {:data-wc :shared-with-me :style {:display :flex :flex-direction :column :gap "2px"}}
         [:div {:style {:font-size "12px" :letter-spacing "1px" :text-transform :uppercase :opacity 0.6
                        :padding "4px 6px"}}
          "Shared with me"]
         (for [{:keys [item-id title]} shared]
           ^{:key item-id}
           [:a {:href (str "/?item=" item-id) :data-wc :shared-item
                :style {:display :flex :align-items :center :gap "8px" :height "32px" :padding "0 6px"
                        :border-radius "4px" :color "inherit" :text-decoration :none :overflow :hidden
                        :white-space :nowrap :text-overflow :ellipsis}}
            [icon {:icon :file-outline-board-20 :width 20 :height 20}]
            (if (str/blank? title) "Untitled" title)])]))))

