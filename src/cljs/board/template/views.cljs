(ns board.template.views
  "The templates dialog of a doc, which the slash menu's Template item opens.
  (The board's is template.browser.views.)"
  (:require [app.root.state]
            [app.root.views :as root-views]
            [board.template.state :as state]
            [red.keyboard.views :as kb]
            [uni.flow :as flow]))

(defn- close! [] (flow/dispatch :app.root.state/close-modal))

(defn- doc-template-dialog
  "The templates for docs the slash menu's Template item opens: a search field
  and the places templates come from at the left, the suggested templates for
  docs at the right (there are none of docs yet). Original: the template
  dialog of a doc."
  []
  [:div {:role :dialog :aria-modal true :data-wc :doc-template-dialog
         :style {:position :absolute :top 0 :left 0 :width "100%" :height "100%" :display :flex
                 :justify-content :center :align-items :center :background "rgba(0,0,0,.4)" :box-sizing :border-box}
         :on-mouse-down #(when (= (.-target %) (.-currentTarget %)) (close!))}
   [kb/bindings {"esc" (fn [] (close!) true)} :modal? true]
   [:div {:style {:display :flex :width "1200px" :height "800px" :max-width "calc(100% - 32px)" :max-height "calc(100% - 32px)"
                  :border-radius "8px" :overflow :hidden :box-shadow "0 6px 24px rgba(0,0,0,.3)"}
          :on-mouse-down #(.stopPropagation %)}
    [:div {:style {:width "267px" :flex-shrink 0 :background "oklch(0.3 0.03 248)" :color "white" :padding "20px"
                   :box-sizing :border-box :display :flex :flex-direction :column :gap "18px"}}
     [:input {:type :text :placeholder "Search templates" :auto-focus true :aria-label "Search templates"
              :style {:padding "8px 12px" :border-radius "6px" :border 0 :background "oklch(0.2 0.03 248)" :color "white" :font "inherit"}}]
     [:div {:style {:font-weight 600 :font-size "14px" :padding "0 10px"}} "My boards"]]
    [:div {:style {:flex 1 :background "oklch(0.98 0.0025 248)" :color "oklch(0.33 0.03 248)" :position :relative
                   :display :flex :flex-direction :column :align-items :center}}
     [:button {:type :button :aria-label "Close" :on-click close!
               :style {:position :absolute :top "16px" :right "16px" :border 0 :background :none :cursor :pointer :font-size "20px"
                       :color "oklch(0.55 0.03 248)"}} "×"]
     [:div {:style {:align-self :flex-start :padding "36px 40px 0" :font-size "20px"}}
      "Suggested templates " [:span {:style {:color "oklch(0.62 0.03 248)"}} "for docs"]]
     [:div {:style {:flex 1 :display :flex :flex-direction :column :justify-content :center :align-items :center :gap "16px"}}
      [:p {:data-wc :no-doc-templates :style {:margin 0 :font-size "20px"}} "Looks like we don’t have a doc template for that yet."]
      [:button {:type :button :data-wc :browse-templates :on-click close!
                :style {:padding "10px 34px" :border 0 :border-radius "4px" :background "rgb(35,134,222)" :color "white"
                        :font "inherit" :cursor :pointer}}
       "Browse all templates ↗"]]]]])

(defmethod root-views/modal-view* ::state/doc-template-dialog [_ _] [doc-template-dialog])
