(ns board.views.embed
  "The Embed tab of a board's Share dialog (the board menu's Embed…): the
  <iframe> code that puts the board on another site, its theme, cropping it
  to the current viewport or showing it as a presentation, and public
  access. Original: tfi (the tab), mfi (the code), ofi (Enable public
  access), pfi (who will see it), qfi (Embed as presentation) and THg (Crop
  to current viewport), main.js:348600-348760.

  The port's public access is a link share (items.share): the code's
  address is /embed/<the link's token>, which lets people in without an
  account (server/src/visitors.rs). \"Enable public access\" makes a link
  that can view; turning it off removes the board's links."
  (:require [board.viewport.main.state]
            [board.viewport.state]
            [board.present.state]
            [common.button :as button]
            [file.model :as file]
            [items.share.state :as share]
            [items.url.opts :as opts]
            [page.switch :as switch]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def themes
  "Original: kfi."
  [["light" "Light"] ["dark" "Dark"] ["system" "Auto"]])

(defn embed-url
  "The address the code shows: the link's /embed/<token>, or (without a link
  anyone can use) the board's own address in embed mode, which only its
  workspace's members can open."
  [{:keys [origin token item-id color-mode vw presentation?]}]
  (let [params (js/URLSearchParams.)]
    (when-not token
      (.set params "item" (str item-id))
      (.set params "embed" "1"))
    (.set params "color-mode" (name (or color-mode :system)))
    (when presentation? (.set params "presentation" "1"))
    (when vw (.set params "vw" vw))
    (str origin (if token (str "/embed/" token) "/") "?" params)))

(defn embed-code
  "Original: mfi."
  [url]
  (str "<iframe style=\"border:none\" width=\"800\" height=\"450\" src=\"" url "\"></iframe>"))

(defn- public-link
  "The board's link anyone can open as the code's: one without a password
  whose address the server can show again."
  [shares]
  (some #(when (and (= "link" (:kind %)) (:token %) (not (:password? %))) %) shares))

(defn- option-row [{:keys [label on? on-change disabled?]}]
  [:div {:style {:display :flex :align-items :center :gap "8px" :opacity (when disabled? 0.5)}}
   [:span {:style {:flex 1}} label]
   [:span {:aria-label label}
    [switch/switch {:on? on? :on-click #(when-not disabled? (on-change (not on?)))}]]])

(defn embed-tab
  "Original: tfi."
  [item-id]
  (r/with-let [theme (r/atom "system") crop? (r/atom false) presentation? (r/atom false) copied? (r/atom false)]
    (let [shares (<sub ::share/shares item-id)
          links (filter #(= "link" (:kind %)) shares)
          link (when (<sub ::share/links-allowed?) (public-link shares))
          vk (<sub :board.viewport.main.state/selected-file-viewport-key)
          can-present? (and vk (<sub :board.present.state/can-present? vk))
          view (when (and @crop? vk) (<sub :board.viewport.state/visible-canvas-rect vk))
          url (embed-url {:origin js/location.origin :token (:token link) :item-id item-id :color-mode @theme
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
       [option-row {:label "Enable public access" :on? (boolean (seq links))
                    :on-change (fn [on?]
                                 (if on?
                                   (flow/dispatch ::share/create-link item-id "viewer")
                                   (when (js/confirm "Remove the board's links? People who use them won't be able to open it any more.")
                                     (doseq [{:keys [share-id]} links]
                                       (flow/dispatch ::share/unshare item-id share-id)))))}])
       ;; Original: pfi.
       [:div {:style {:font-size "13px" :opacity 0.8} :data-wc :embed-audience}
        (cond
          (not (<sub ::share/links-allowed?)) "⚠️ Public link access is turned off for this workspace: only its members will be able to see the content."
          link "Anyone will be able to see the content."
          (seq links) "⚠️ The board's links have a password (or were made before they could be shown again): make one without a password to embed it."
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
