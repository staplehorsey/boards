(ns items.removed.views
  "The deleted items of a file, at the right of the page: \"Deleted pages\"
  of a tabbed folder, \"Deleted files\" of a board or doc, each with
  Permanently delete and Restore and who deleted it when, or \"No pages have
  been deleted from this file.\"; and the menu row that opens it (\"Show
  deleted files\", \"Show deleted nested files\", \"Show deleted pages\", with
  the count). Original: items.removed.views (ZAh/fBh for removed-items, Xgi,
  Vgi, Wgi, the count Ygi and the menu row ahi; main.js:350486-350660,
  505538-505600)."
  (:require [common.ago :refer [ago]]
            [common.icon :refer [icon]]
            [common.menu :refer [menu-item]]
            [common.tooltip :refer [tooltip]]
            [items.model :as model]
            [items.removed.state :as state]
            [items.state]
            [items.views.meta :as meta]
            [account.avatar.state]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private fg "var(--us-fg-base-3a2db074)")
(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def ^:private bg "var(--us-bg-base-4315fdef)")
(def ^:private border "var(--us-border-base-1a2a8605)")

(defn- count-badge
  "Original: Ygi."
  [parent-id]
  (let [n (<sub ::state/removed-items-count parent-id)]
    (when (pos? n)
      [:span {:data-wc "removed-items-count"
              :style {:margin-left "8px" :padding "0 6px" :border-radius "8px" :font-size "12px" :line-height "18px"
                      :background "var(--us-bg-subtle-elevated-a46dd303)" :color "var(--us-fg-base-elevated-88b39708)"}}
       n])))

(defn menu-row
  "\"Show deleted files\" (a board), \"Show deleted nested files\" (a doc) or
  \"Show deleted pages\" (a tabbed folder), for whoever can edit it.
  Original: ahi."
  [item title]
  (when (= :readwrite (:access item))
    [menu-item {:title [[:span title [count-badge (:item-id item)]]] :icon :delete-outline-20
                :container-props {:data-wc :show-deleted-menu-item}
                :on-click #(flow/dispatch ::state/open (:item-id item))}]))

(defn- small-button [{:keys [label on-click data-wc]} icon-name]
  [tooltip {:tooltip label :alignment :top :distance 6}
   [:button {:type :button :aria-label label :data-wc data-wc :on-click on-click
             :style {:width "28px" :height "28px" :border :none :border-radius "4px" :background :transparent
                     :color fg-subtle :cursor :pointer :display :flex :align-items :center :justify-content :center :padding 0}}
    [icon {:icon icon-name}]]])

(defn- row
  "Original: Vgi."
  [item]
  (let [by (<sub :account.avatar.state/user-avatar (get-in item [:data :removed-by]))
        at (get-in item [:data :removed])
        label (model/item-label item)]
    [:div {:data-wc "removed-item" :style {:padding "10px 0" :border-bottom (str "1px solid " border)}}
     [:div {:style {:display :flex :align-items :center :gap "8px"}}
      [meta/item-icon item {}]
      [:span {:style {:flex 1 :min-width 0 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap :font-weight 500}}
       (if (seq label) label "Untitled")]
      [small-button {:label "Permanently delete" :data-wc "removed-item-delete"
                     :on-click #(flow/dispatch ::state/delete-permanently (:item-id item))}
       :delete-outline-20]
      [small-button {:label "Restore" :data-wc "removed-item-restore"
                     :on-click #(flow/dispatch ::state/restore (:item-id item))}
       :history-20]]
     [:div {:style {:font-size "12px" :color fg-subtle :margin-top "2px"}}
      "Deleted " (when at (ago (if (.-getTime ^js at) at (js/Date. (str at)))))
      (when-let [n (not-empty (:name by))] [:<> " by " n])]]))

(defn panel
  "Shown while a file's deleted items are open. Original: the aside of
  removed-items (360 px)."
  []
  (when-let [parent-id (<sub ::state/open-parent-id)]
    (let [parent (<sub :items.state/item parent-id)
          items (<sub ::state/removed-items parent-id)
          pages? (= :multipage (:item-type parent))]
      [:aside {:data-wc "removed-items" :aria-label (if pages? "Deleted pages" "Deleted files")
               :style {:position :fixed :top "48px" :right 0 :bottom 0 :width "360px" :z-index 900 :background bg :color fg
                       :border-left (str "1px solid " border) :box-shadow "-2px 0 12px rgba(15,18,21,.08)"
                       :display :flex :flex-direction :column :font-family "Dinsical,system-ui,sans-serif" :font-size "14px"}}
       [:div {:style {:display :flex :align-items :center :height "48px" :padding "0 8px 0 16px" :flex-shrink 0
                      :border-bottom (str "1px solid " border)}}
        [:div {:style {:flex 1 :font-weight 600}} (if pages? "Deleted pages" "Deleted files")]
        [small-button {:label "Close" :data-wc "removed-items-close" :on-click #(flow/dispatch ::state/close)} :close-20]]
       [:div {:style {:flex 1 :overflow-y :auto :padding "0 16px"}}
        (if (empty? items)
          [:div {:data-wc "removed-items-empty" :style {:padding "16px 0" :color fg-subtle}}
           (if pages?
             "No pages have been deleted from this file."
             (str "No files have been deleted from this " (model/item-type-name parent) "."))]
          (for [i items] ^{:key (str (:item-id i))} [row i]))]])))
