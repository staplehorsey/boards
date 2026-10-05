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

(defn- template-row [{:keys [item-id] :as item} vk]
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
                          :on-click #(flow/dispatch ::state/use-template item-id)}
    "Use"]])

(defn- template-dialog [{:keys [viewport-key]}]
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
                (map (fn [item] ^{:key (:item-id item)} [template-row item viewport-key]))
                templates)
          [:p {:data-wc :no-templates :style {:opacity 0.7 :margin 0}}
           (if (str/blank? q)
             "No templates yet. Open a board and choose Save as template in its menu."
             "No templates match.")])]])))

(defmethod root-views/modal-view* ::state/template-dialog [_ args] [template-dialog args])
