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
            [page.switch :as switch]
            [uni.flow :as flow :refer [<sub]]))

(defn- close! [] (flow/dispatch :app.root.state/set-modal-view nil))

(defn- language-row [code name current?]
  [:div {:role "radio" :aria-checked current? :data-language code
         :on-click #(flow/dispatch :editor.spelling.state/set-language code)
         :style {:display :flex :align-items :center :gap "8px" :height "30px" :padding "0 8px" :border-radius "5px"
                 :cursor :pointer :background (when current? "oklch(0.93 0.01 248)")}}
   [:span {:style {:flex 1}} name]
   (when current? [icon {:icon :check-20}])])

(defn- dialog-view []
  (let [on? (<sub :editor.spelling.state/check-spelling?)
        current (spelling/current-language)]
    [dialog/dialog {:on-close close! :aria-labelledby "spelling-settings-title"}
     [:div {:data-wc "spelling-settings"
            :style {:background "var(--us-bg-page-b93984ee, white)" :border-radius "10px" :width "360px" :max-width "100%"
                    :padding "16px" :display :flex :flex-direction :column :gap "12px" :position :relative
                    :box-shadow "0 8px 28px rgba(0,0,0,.25)" :font-family "Dinsical,system-ui,sans-serif" :font-size "14px"}}
      [:strong {:id "spelling-settings-title" :style {:font-size "16px"}} "Spelling settings"]
      [:div {:style {:display :flex :align-items :center :justify-content :space-between}}
       [:span "Check spelling"]
       [switch/switch {:on? on? :on-click #(flow/dispatch :editor.spelling.state/set-check-spelling (not on?))}]]
      (when on?
        (into [:div {:role "radiogroup" :aria-label "Language" :style {:display :flex :flex-direction :column :max-height "260px" :overflow :auto}}]
              (for [[code {:keys [name]}] (sort-by (comp :name val) packs/packs)]
                ^{:key code} [language-row code name (= code current)])))
      [:button {:type "button" :on-click close! :aria-label "Close settings"
                :style {:position :absolute :top "10px" :right "10px" :border 0 :background :none :cursor :pointer}}
       [icon {:icon :close-20}]]]]))

(defmethod root-views/modal-view* settings/dialog-id [_ & _] [dialog-view])
