(ns common.backlinks.views
  "The backlinks panel of a board or doc: a list of the files that mention it,
  each with the text around the mention, and the titlebar's button that
  shows or hides it. Original: common.backlinks.views."
  (:require [common.backlinks.state :as state]
            [common.icon :refer [icon]]
            [file.model :as file]
            [items.model :as items-model]
            [items.url]
            [items.views.titlebar :as titlebar]
            [uni.flow :as flow :refer [<sub]]))

(defn- icon-of [item]
  (case (:item-type item)
    :folder :folder-outline-20
    :multipage :folder-outline-tabbed-20
    (if (= :page (file/file-type item)) :file-doc-outline-2-20 :file-outline-board-20)))

(defn panel
  "The panel of the backlinks of item `item-id`, when it is open. `style` places it."
  [item-id style]
  (when (<sub ::state/open? item-id)
    (let [links (<sub ::state/backlinks item-id)]
      [:div {:data-wc "backlinks" :role "region" :aria-label "Backlinks"
             :style (merge {:box-sizing :border-box :max-width "var(--ideal-text-width, 700px)" :margin "0 auto" :padding "20px 0 36px"
                            :color "var(--us-fg-base-3a2db074)" :font-family "Dinsical,system-ui,sans-serif"}
                           style)}
       [:div {:style {:display :flex :align-items :center :gap "6px" :font-size "13px" :font-weight 600 :margin-bottom "10px"
                      :color "var(--us-fg-subtle-ec02c4a4)"}}
        [icon {:icon :backlinks-20 :width 16 :height 16}]
        (str "Backlinks" (when (seq links) (str " (" (count links) ")")))]
       (if (empty? links)
         [:div {:style {:font-size "14px" :color "var(--us-fg-subtler-5522f09d)"}} "No files link to this one."]
         (for [{:keys [item excerpts]} links]
           ^{:key (str (:item-id item))}
           [:a {:href (<sub :items.url/labeled-route item) :data-wc "backlink"
                :style {:display :block :padding "8px 10px" :border-radius "6px" :color :inherit :text-decoration :none
                        :margin-bottom "4px" :border "1px solid var(--us-border-subtle-7ef9e9b5)" :background "var(--us-bg-base-4315fdef)"}}
            [:div {:style {:display :flex :align-items :center :gap "8px" :font-size "14px" :font-weight 600}}
             [icon {:icon (icon-of item) :width 16 :height 16}]
             (or (not-empty (items-model/item-label item)) "untitled")]
            (for [[i text] (map-indexed vector (take 3 excerpts))]
              ^{:key i}
              [:div {:style {:font-size "13px" :color "var(--us-fg-subtle-ec02c4a4)" :margin-top "4px" :padding-left "24px"
                             :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}}
               text])]))])))

(defn button
  "The titlebar's button that shows or hides the backlinks of `item`."
  [item]
  (let [open? (<sub ::state/open? (:item-id item))]
    [titlebar/group-button {:aria {:label (if open? "Hide backlinks" "Show backlinks") :pressed (boolean open?)}
                            :tooltip (if open? "Hide backlinks" "Show backlinks")
                            :selected? (boolean open?)
                            :data-wc "backlinks-button"
                            :on-click #(flow/dispatch ::state/toggle-open (:item-id item))}
     [icon {:icon :backlinks-20}]]))
