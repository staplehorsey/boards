(ns board.views.embed
  "The Embed tab of a board's Share dialog (the board menu's Embed…): the
  <iframe> code that puts the board on another site, its theme, cropping it
  to the current viewport or showing it as a presentation, and public
  access. Original: tfi (the tab), mfi (the code), ofi (Enable public
  access), pfi (who will see it), qfi (Embed as presentation) and THg (Crop
  to current viewport), main.js:348600-348760.

  The code's address is /embed/<the board's short id>, as the original's; the
  server lets people in without an account when the board's public access
  is on (server/src/visitors.rs). \"Enable public access\" sets it to view
  without a password (nij); turning it off turns it off."
  (:require [board.viewport.main.state]
            [board.viewport.state]
            [board.present.state]
            [common.button :as button]
            [file.model :as file]
            [items.model :as model]
            [items.share.state :as share]
            [items.url.opts :as opts]
            [page.switch :as switch]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def themes
  "Original: kfi."
  [["light" "Light"] ["dark" "Dark"] ["system" "Auto"]])

(defn embed-url
  "The address the code shows. Original: mfi (/embed/<short id>?color-mode=…)."
  [{:keys [origin item-id color-mode vw presentation?]}]
  (let [params (js/URLSearchParams.)]
    (.set params "color-mode" (name (or color-mode :system)))
    (when presentation? (.set params "presentation" "1"))
    (when vw (.set params "vw" vw))
    (str origin "/embed/" (model/short-id item-id) "?" params)))

(defn embed-code
  "Original: mfi."
  [url]
  (str "<iframe style=\"border:none\" width=\"800\" height=\"450\" src=\"" url "\"></iframe>"))

(defn- option-row [{:keys [label on? on-change disabled?]}]
  [:div {:style {:display :flex :align-items :center :gap "8px" :opacity (when disabled? 0.5)}}
   [:span {:style {:flex 1}} label]
   [:span {:aria-label label}
    [switch/switch {:on? on? :on-click #(when-not disabled? (on-change (not on?)))}]]])

(defn embed-tab
  "Original: tfi."
  [item-id]
  (r/with-let [theme (r/atom "system") crop? (r/atom false) presentation? (r/atom false) copied? (r/atom false)]
    (let [{:keys [access] :as public} (<sub ::share/public item-id)
          on? (and public (not= "disabled" access))
          open? (and on? (not (:password? public)) (<sub ::share/links-allowed?))
          vk (<sub :board.viewport.main.state/selected-file-viewport-key)
          can-present? (and vk (<sub :board.present.state/can-present? vk))
          view (when (and @crop? vk) (<sub :board.viewport.state/visible-canvas-rect vk))
          url (embed-url {:origin js/location.origin :item-id item-id :color-mode @theme
                          :presentation? (and can-present? @presentation?)
                          :vw (when view (opts/encode {:vw (select-keys view [:x :y :width :height])}))})
          code (embed-code url)]
      [:div {:style {:display :flex :flex-direction :column :gap "12px"} :data-wc :embed-tab}
       [:label {:id "embed-color-mode-select" :style {:display :flex :align-items :center :gap "8px"}}
        [:span {:style {:flex 1}} "Theme"]
        [:select {:value @theme :aria-label "Theme" :style {:font "inherit" :padding "4px"}
                  :on-change #(reset! theme (.. % -target -value))}
         (for [[v label] themes] ^{:key v} [:option {:value v} label])]]
       [option-row {:label "Crop to current viewport" :on? @crop? :disabled? (nil? vk)
                    :on-change #(reset! crop? %)}]
       (when can-present?
         [option-row {:label "Embed as presentation" :on? @presentation?
                      :on-change #(do (reset! presentation? %) (when % (reset! crop? false)))}])
       (when (<sub ::share/links-allowed?)
       [option-row {:label "Enable public access" :on? (boolean on?) :disabled? (not (:can-change? public))
                    :on-change (fn [on]
                                 (flow/dispatch ::share/set-public-access item-id
                                                (if on {:access "view" :password nil} {:access "disabled"})))}])
       ;; Original: pfi.
       [:div {:style {:font-size "13px" :opacity 0.8} :data-wc :embed-audience}
        (cond
          (not (<sub ::share/links-allowed?)) "⚠️ Public link access is turned off for this workspace: only its members will be able to see the content."
          open? "Anyone will be able to see the content."
          on? "⚠️ The board's public access has a password: people will be asked for it."
          :else "⚠️ Only workspace members will be able to see the content.")]
       [:textarea {:read-only true :value code :aria-label "Embed code" :data-wc :embed-code :rows 4
                   :style {:font-family "ui-monospace,monospace" :font-size "12px" :padding "8px" :resize :none}
                   :on-focus #(.select (.-target %))}]
       [button/styled-button {:variant :primary :size :s
                              :on-click (fn []
                                          (some-> js/navigator .-clipboard (.writeText code))
                                          (reset! copied? true)
                                          (js/setTimeout #(reset! copied? false) 1000))}
        (if @copied? "Copied" "Copy")]])))

(defn embeddable?
  "Whether the item has an Embed tab: boards only (the original hides
  Embed… for docs and folders)."
  [item]
  (and (= :file (:item-type item)) (= :board (file/file-type item))))
