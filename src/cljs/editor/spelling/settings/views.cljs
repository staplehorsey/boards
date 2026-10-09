(ns editor.spelling.settings.views
  "The Spelling settings dialog: the Check spelling switch and the language
  blocks are checked in. Original: the dialog of modal id UOg (main.js:478560;
  its switch is A_d, its languages XDe), opened by the Spelling settings
  command and the bar's overflow menu."
  (:require [app.root.state]
            [app.root.views :as root-views]
            [common.dialog :as dialog]
            [common.icon :refer [icon]]
            [editor.spelling.packs :as packs]
            [editor.spelling.settings :as settings]
            [editor.spelling.state :as spelling]
            [clojure.string :as str]
            [page.switch :as switch]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- close! [] (flow/dispatch :app.root.state/set-modal-view nil))

(defn- language-row [code name current?]
  [:div {:role "radio" :aria-checked current? :data-language code
         :on-click #(flow/dispatch :editor.spelling.state/set-language code)
         :style {:display :flex :align-items :center :gap "8px" :height "30px" :padding "0 8px" :border-radius "5px"
                 :cursor :pointer :background (when current? "var(--us-bg-menu-item-selected-bd5fea49)")}}
   [:span {:style {:flex 1}} name]
   (when current? [icon {:icon :check-20}])])

(defn- dictionary-editor
  "Your dictionary: the words, an Edit link opening a box for them."
  []
  (let [editing? (r/atom false)
        text (r/atom "")]
    (fn []
      [:div {:data-wc "user-dictionary" :style {:display :flex :flex-direction :column :gap "6px"}}
       [:div {:style {:display :flex :align-items :center :justify-content :space-between}}
        [:span "Your dictionary"]
        (when-not @editing?
          [:button {:type "button" :style {:border 0 :background :none :cursor :pointer :color "var(--us-fg-accent-blue-5536ed72)"}
                    :on-click (fn [] (reset! text (str/join ", " (sort @spelling/user-words))) (reset! editing? true))}
           "Edit"])]
       (if @editing?
         [:<>
          [:textarea {:value @text :rows 4 :auto-focus true :aria-label "Your dictionary"
                      :on-change #(reset! text (.. % -target -value))
                      :style {:width "100%" :box-sizing :border-box :padding "6px" :border "1px solid var(--us-border-base-1a2a8605)" :border-radius "5px" :font "inherit"
                              :background "var(--us-bg-base-4315fdef)" :color "var(--us-fg-base-3a2db074)"}}]
          [:div {:style {:font-size "12px" :opacity 0.6}} "Separate words with space or comma."]
          [:div {:style {:display :flex :justify-content :flex-end :gap "8px"}}
           [:button {:type "button" :on-click #(reset! editing? false)} "Cancel"]
           [:button {:type "button" :on-click (fn [] (flow/dispatch-sync :editor.spelling.state/set-user-words @text) (reset! editing? false))} "Save"]]]
         [:div {:style {:font-size "13px" :opacity 0.7 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}}
          (if (seq @spelling/user-words) (str/join ", " (sort @spelling/user-words)) "No words yet")])])))

(defn- languages
  "The language rows, narrowed by the search box over them."
  [current]
  (let [query (r/atom "")]
    (fn [current]
      (let [q (str/lower-case (str/trim @query))]
        [:<>
         [:input {:type "search" :placeholder "Search languages…" :aria-label "Search languages" :value @query
                  :on-change #(reset! query (.. % -target -value))
                  :style {:padding "6px 8px" :border "1px solid var(--us-border-base-1a2a8605)" :border-radius "5px" :font "inherit"
                              :background "var(--us-bg-base-4315fdef)" :color "var(--us-fg-base-3a2db074)"}}]
         (into [:div {:role "radiogroup" :aria-label "Language" :style {:display :flex :flex-direction :column :max-height "260px" :overflow :auto}}]
               (for [[code {:keys [name]}] (sort-by (comp :name val) packs/packs)
                     :when (str/includes? (str/lower-case name) q)]
                 ^{:key code} [language-row code name (= code current)]))]))))

(defn- dialog-view []
  (let [on? (<sub :editor.spelling.state/check-spelling?)
        current (spelling/current-language)]
    [dialog/dialog {:on-close close! :aria-labelledby "spelling-settings-title"}
     [:div {:data-wc "spelling-settings"
            :style {:background "var(--us-bg-modal-76872b93)" :color "var(--us-fg-base-3a2db074)" :border-radius "10px" :width "360px" :max-width "100%"
                    :padding "16px" :display :flex :flex-direction :column :gap "12px" :position :relative
                    :box-shadow "0 8px 28px rgba(0,0,0,.25)" :font-family "Dinsical,system-ui,sans-serif" :font-size "14px"}}
      [:strong {:id "spelling-settings-title" :style {:font-size "16px"}} "Spelling settings"]
      [:div {:style {:display :flex :align-items :center :justify-content :space-between}}
       [:span "Check spelling"]
       [switch/switch {:on? on? :on-click #(flow/dispatch :editor.spelling.state/set-check-spelling (not on?))}]]
      (when on? [dictionary-editor])
      (when on? [languages current])
      [:button {:type "button" :on-click close! :aria-label "Close settings"
                :style {:position :absolute :top "10px" :right "10px" :border 0 :background :none :cursor :pointer}}
       [icon {:icon :close-20}]]]]))

(defmethod root-views/modal-view* settings/dialog-id [_ & _] [dialog-view])
