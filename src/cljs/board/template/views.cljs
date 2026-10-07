(ns board.template.views
  "The template browser: a search field over the saved templates, each with
  Insert (into the open board) and Use (a new board). Original: the template
  dialog (main.js, opened by :board.template.state/open-template-dialog); the
  original's gallery is served by the templates service, this lists the
  user's own templates (template.state)."
  (:require [app.root.state]
            [app.root.views :as root-views]
            [board.template.state :as state]
            [clojure.string :as str]
            [common.button :as button]
            [items.model :as model]
            [red.keyboard.views :as kb]
            [reagent.core :as r]
            [template.state :as template]
            [uni.flow :as flow :refer [<sub]]))

(defn- close! [] (flow/dispatch :app.root.state/close-modal))

(defn- template-row [{:keys [item-id] :as item} vk location-id]
  [:li {:data-wc :template-row
        :style {:display :flex :align-items :center :gap "8px" :padding "8px 4px"
                :border-bottom "1px solid rgba(128,128,128,.25)"}}
   [:span {:style {:flex 1 :min-width 0 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}}
    (model/item-label item)]
   (when (:file-id vk)
     [button/styled-button {:variant :flat :size :s :data-wc :template-insert
                            :on-click #(flow/dispatch ::state/insert-template item-id vk)}
      "Insert"])
   [button/styled-button {:variant :primary :size :s :data-wc :template-use
                          :on-click #(flow/dispatch ::state/use-template item-id location-id)}
    "Use"]])

(defn- template-dialog [{:keys [viewport-key location-id]}]
  (r/with-let [text (r/atom "")]
    (let [q (str/lower-case (str/trim @text))
          templates (filter #(str/includes? (str/lower-case (str (model/item-label %))) q) (<sub ::template/templates))]
      [:div {:role :dialog :aria-modal true :data-wc :template-dialog
             :style {:position :absolute :top 0 :left 0 :width "100%" :height "100%" :display :flex
                     :justify-content :center :align-items :flex-start :padding "14vh 16px"
                     :background "rgba(0,0,0,.4)" :box-sizing :border-box}
             :on-mouse-down #(when (= (.-target %) (.-currentTarget %)) (close!))}
       [kb/bindings {"esc" (fn [] (close!) true)} :modal? true]
       [:div {:style {:background "Canvas" :color "CanvasText" :border-radius "8px" :width "480px" :max-width "100%"
                      :max-height "100%" :display :flex :flex-direction :column :padding "16px" :gap "8px"
                      :box-shadow "0 6px 24px rgba(0,0,0,.3)"}
              :on-mouse-down #(.stopPropagation %)}
        [:strong "Templates"]
        [:input {:type :text :placeholder "Search templates" :auto-focus true :value @text
                 :aria-label "Search templates"
                 :style {:padding "8px" :font "inherit"}
                 :on-change #(reset! text (.. % -target -value))}]
        (if (seq templates)
          (into [:ul {:style {:list-style :none :margin 0 :padding 0 :overflow :auto}}]
                (map (fn [item] ^{:key (:item-id item)} [template-row item (when-not location-id viewport-key) location-id]))
                templates)
          [:p {:data-wc :no-templates :style {:opacity 0.7 :margin 0}}
           (if (str/blank? q)
             "No templates yet. Open a board and choose Save as template in its menu."
             "No templates match.")])]])))

(defmethod root-views/modal-view* ::state/template-dialog [_ args] [template-dialog args])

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
