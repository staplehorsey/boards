(ns ai.chat.views
  "The AI chat sidebar: a panel on the right of the page where the user talks
  to the agent. Original: ai.chat.views/ai-chat (Rog with its header Log, the
  chat menu (chat-select, grouped Today … More than 6 months ago), the empty
  state and starter prompts, the messages Hkg, the input Bkg with its
  attachments (chg \"Attach image\", bhg, dhg \"Drop image to attach\"), and the
  tool calls' \"Arguments\" and \"Result\"; main.js:296380-301300), and the
  confirmation the agent waits on (ai.mcp.confirm, Nkg: \"Delete items?\").
  What the panel offers: a header with the chat's name (a menu of the
  person's chats) and the buttons New chat, Expand and Close chat; an empty
  state with example prompts (which can be hidden, \"Hide examples\", and
  brought back, \"Un-hide starter prompts\"); the messages (the user's, with
  their images, the agent's, and the tool calls the agent made, each with its
  arguments); \"Thinking…\" while it works; and the input, \"Ask Boards
  agent…\", that sends on Enter and stops with Stop, takes images (picked,
  pasted or dropped), and picks the model where the server offers several.
  With billing on, a workspace that used its AI credits gets the original's
  message (lhg): \"You’ve used all of your AI credits.\", Buy more credits,
  or use Boards with Claude, ChatGPT or other AI tools (the MCP endpoint, in
  Settings → Developers). With billing off there is no meter."
  (:require [common.select :as select]
            [uni.core :refer [css cx]]
            [ai.chat.state :as state]
            [clojure.string :as str]
            [common.button :as button]
            [common.dialog :as dialog]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [items.model]
            [items.state]
            [red.react :as react]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]
            [workspace.settings.state]
            [workspace.state.get]))

(def ^:private fg "var(--us-fg-base-3a2db074)")
(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def ^:private bg "var(--us-bg-base-4315fdef)")
(def ^:private bg-subtle "var(--us-bg-subtle-2de10dc3)")
(def ^:private border "var(--us-border-base-1a2a8605)")
(def ^:private danger "var(--us-fg-accent-danger-b6a01cf0)")

(defn- icon-button [{:keys [label on-click data-wc disabled?]} icon-name]
  [tooltip {:tooltip label :alignment :bottom :distance 8}
   [:button {:type :button :aria-label label :on-click on-click :data-wc data-wc :disabled disabled?
             :style {:width "28px" :height "28px" :border :none :border-radius "4px" :background :transparent :color fg-subtle
                     :cursor (if disabled? :default :pointer) :display :flex :align-items :center :justify-content :center
                     :flex-shrink 0 :padding 0 :opacity (when disabled? 0.5)}}
    [icon {:icon icon-name}]]])

(defn- image-url [{:keys [media-type data]}] (str "data:" media-type ";base64," data))

;; The image the person clicked, shown large. Original: Wgg.
(defonce ^:private viewing (r/atom nil))

(defn- image-view []
  (when-let [img @viewing]
    [:div {:style {:position :fixed :inset 0 :z-index 1200}}
     [dialog/dialog {:on-close #(reset! viewing nil)}
      [:img {:data-wc "ai-image-view" :src (image-url img) :alt "attachment" :on-click #(reset! viewing nil)
             :style {:max-width "90vw" :max-height "72vh" :border-radius "8px" :background bg :cursor :zoom-out}}]]]))

;; ---------------------------------------------------------------------------
;; The chat menu

(def ^:private day-ms (* 24 60 60 1000))

(defn- group-of
  "Original: Flg's groups (Elg)."
  [now updated]
  (let [t (.getTime (js/Date. updated))
        d (js/Date. now)
        month-ago (.getTime (doto (js/Date. now) (.setMonth (dec (.getMonth d)))))
        half-year-ago (.getTime (doto (js/Date. now) (.setMonth (- (.getMonth d) 6))))]
    (cond (> t (- now day-ms)) :today
          (> t (- now (* 7 day-ms))) :week
          (> t month-ago) :month
          (> t half-year-ago) :half-year
          :else :older)))

(def ^:private groups
  [[:today "Today"] [:week "This week"] [:month "This month"] [:half-year "Last 6 months"] [:older "More than 6 months ago"]])

(defn- chat-row [{:keys [title current? on-click]}]
  [:button {:type :button :role :menuitem :data-wc "ai-chat-menu-item" :aria-current (when current? "true") :on-click on-click
            :style {:display :flex :align-items :center :gap "8px" :width "100%" :padding "6px 8px" :border :none :border-radius "4px"
                    :background (if current? bg-subtle :transparent) :color fg :cursor :pointer :font "inherit" :text-align :left}}
   [:span {:style {:flex 1 :min-width 0 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}} title]
   (when current? [icon {:icon :check-20 :width 16 :height 16}])])

(defn- chat-menu [close!]
  (let [chats (<sub ::state/chats)
        current (<sub ::state/current-chat-id)
        messages (<sub ::state/messages)
        now (js/Date.now)
        by-group (group-by #(group-of now (:updated %)) chats)
        new? (and (nil? current) (empty? messages))]
    [:div {:role :menu :data-wc "ai-chat-menu"
           :style {:position :absolute :top "44px" :left "8px" :right "8px" :max-height "60vh" :overflow-y :auto :z-index 2
                   :background bg :border (str "1px solid " border) :border-radius "8px" :padding "4px"
                   :box-shadow "0 4px 16px rgba(15,18,21,.12)"}}
     (doall
      (for [[k label] groups
            :let [rows (get by-group k)]
            :when (or (seq rows) (and (= k :today) (not new?)))]
        ^{:key k}
        [:div {:style {:padding "4px 0"}}
         [:div {:style {:padding "4px 8px" :font-size "12px" :color fg-subtle}} label]
         (when (and (= k :today) (not new?))
           [chat-row {:title "New chat" :on-click #(do (close!) (flow/dispatch ::state/new-chat))}])
         (for [{:keys [chat-id title]} rows]
           ^{:key chat-id}
           [chat-row {:title (state/title-of title) :current? (= (str chat-id) (str current))
                      :on-click #(do (close!) (when-not (= (str chat-id) (str current)) (flow/dispatch ::state/open-chat chat-id)))}])]))]))

(defn- header []
  (r/with-let [menu? (r/atom false)]
    (let [title (<sub ::state/title)
          fullscreen? (<sub ::state/fullscreen?)
          messages (<sub ::state/messages)
          chats (<sub ::state/chats)
          close! #(reset! menu? false)]
      [:div {:style {:position :relative :display :flex :align-items :center :gap "4px" :padding "0 8px 0 10px" :height "48px"
                     :flex-shrink 0 :border-bottom (str "1px solid " border)}}
       [:button {:type :button :aria-haspopup :menu :aria-expanded @menu? :disabled (empty? chats)
                 :on-click #(swap! menu? not)
                 :style {:flex 1 :min-width 0 :display :flex :align-items :center :gap "4px" :border :none :background :transparent
                         :color fg :font "inherit" :font-weight 600 :padding "4px 6px" :border-radius "4px"
                         :cursor (if (seq chats) :pointer :default) :text-align :left}}
        [:span {:data-wc "ai-chat-title" :style {:overflow :hidden :text-overflow :ellipsis :white-space :nowrap}} title]
        (when (seq chats) [icon {:icon :chevron-down-20 :width 16 :height 16}])]
       (when @menu?
         [:<>
          [:div {:style {:position :fixed :inset 0 :z-index 1} :on-click close!}]
          [chat-menu close!]])
       (when (seq messages)
         [icon-button {:label "New chat" :data-wc "ai-chat-new" :on-click #(flow/dispatch ::state/new-chat)} :plus-20])
       [icon-button {:label (if fullscreen? "Collapse chat" "Expand chat") :data-wc "ai-chat-fullscreen"
                     :on-click #(flow/dispatch ::state/set-fullscreen (not fullscreen?))}
        (if fullscreen? :collapse-20 :expand-20)]
       [icon-button {:label "Close chat" :data-wc "ai-chat-close" :on-click #(flow/dispatch ::state/set-open false)} :close-20]])))

;; ---------------------------------------------------------------------------
;; Messages

(defn- pretty [v]
  (try (js/JSON.stringify (clj->js v) nil 2) (catch :default _ (str v))))

(defn- tool-call
  "One tool the agent used: its name, with its arguments (and what went
  wrong, when something did) under it. Original: the tool call rows with
  \"Arguments\" and \"Result\"."
  [{:keys [name input error]}]
  (r/with-let [open? (r/atom false)]
    [:div {:data-wc "ai-tool-call" :style {:font-size "13px" :border (str "1px solid " border) :border-radius "6px" :overflow :hidden}}
     [:button {:type :button :aria-expanded @open? :on-click #(swap! open? not)
               :style {:display :flex :align-items :center :gap "6px" :width "100%" :padding "6px 8px" :border :none
                       :background :transparent :color (if error danger fg-subtle) :cursor :pointer :font "inherit" :text-align :left}}
      [icon {:icon (if error :close-20 :check-2-20) :width 16 :height 16}]
      [:span {:style {:flex 1}} (str (if error "Couldn't use " "Used ") name)]
      [icon {:icon (if @open? :chevron-up-20 :chevron-down-20) :width 16 :height 16}]]
     (when @open?
       [:div {:style {:padding "0 8px 8px"}}
        [:div {:style {:font-weight 600 :margin-bottom "2px"}} "Arguments"]
        [:pre {:style {:margin 0 :white-space :pre-wrap :word-break :break-word :font-size "12px" :max-height "200px" :overflow :auto}}
         (pretty input)]
        (when error
          [:<>
           [:div {:style {:font-weight 600 :margin "6px 0 2px"}} "Result"]
           [:div {:style {:color danger}} error]])])]))

(defn- message-images
  "The images of a question. Original: ehg."
  [images]
  [:div {:style {:display :flex :flex-wrap :wrap :gap "6px" :justify-content :flex-end}}
   (for [[i img] (map-indexed vector images)]
     ^{:key i}
     [:button {:type :button :aria-label "attachment" :data-wc "ai-message-image" :on-click #(reset! viewing img)
               :style {:padding 0 :border (str "1px solid " border) :border-radius "8px" :overflow :hidden :cursor :zoom-in
                       :background bg :max-width "160px"}}
      [:img {:src (image-url img) :alt "attachment" :style {:display :block :max-width "160px" :max-height "120px"}}]])])

(defn- credits-exhausted
  "Out of AI credits. Original: lhg."
  []
  (let [developers #(flow/dispatch :workspace.settings.state/open-settings :developers)
        tool-link (fn [label]
                    [:a {:href "#" :style {:color fg-subtle :text-decoration :underline}
                         :on-click #(do (.preventDefault %) (developers))}
                     label])]
    [:div {:data-wc "ai-credits-exhausted" :style {:display :flex :flex-direction :column :align-items :center :gap "8px" :margin "8px 0"}}
     [:div {:style {:color danger}} "You’ve used all of your AI credits."]
     [button/styled-button {:variant :primary :size :s :data-wc :ai-buy-credits
                            :on-click #(flow/dispatch :workspace.settings.state/open-settings :billing)}
      "Buy more credits"]
     [:div {:style {:color fg-subtle}} "or"]
     [:div {:style {:color fg-subtle :text-align :center}}
      "Use Boards with " [tool-link "Claude"] ", " [tool-link "ChatGPT"] " or other " [tool-link "AI tools"]]]))

(defn- add-a-key
  "No AI key yet: how to add one (Settings → AI). Bring your own AI."
  []
  (let [admin? (<sub :workspace.state.get/admin?)]
    [:div {:data-wc "ai-add-key" :style {:display :flex :flex-direction :column :align-items :center :gap "8px" :margin "8px 0"
                                          :text-align :center}}
     [:div {:style {:font-weight 500}} "Add an AI key to use the agent"]
     [:div {:style {:color fg-subtle :font-size "13px"}}
      "Use your own key from Anthropic, OpenRouter, OpenAI, Google Gemini, xAI or Mistral, or a model you run yourself (Ollama, LM Studio)."]
     [:div {:style {:display :flex :gap "8px"}}
      [button/styled-button {:variant :primary :size :s :data-wc :ai-add-my-key
                             :on-click #(flow/dispatch :workspace.settings.state/open-settings :my-ai)}
       "Add your key"]
      (when admin?
        [button/styled-button {:variant :secondary :size :s :data-wc :ai-add-workspace-key
                               :on-click #(flow/dispatch :workspace.settings.state/open-settings :ai)}
         "Add a workspace key"])]]))

(defn- message [{:keys [role text tool-calls error? images credits-exhausted? no-key?]}]
  (if (= :user role)
    [:div {:style {:align-self :flex-end :max-width "85%" :display :flex :flex-direction :column :gap "6px" :align-items :flex-end}}
     (when (seq images) [message-images images])
     (when-not (= "" text)
       [:div {:data-wc "ai-message-user" :style {:background bg-subtle :border-radius "10px" :padding "8px 12px" :white-space :pre-wrap
                                                 :word-break :break-word}}
        text])]
    [:div {:data-wc "ai-message-agent" :style {:display :flex :flex-direction :column :gap "8px" :max-width "100%"}}
     (for [[i c] (map-indexed vector tool-calls)]
       ^{:key i} [tool-call c])
     (cond
       credits-exhausted? [credits-exhausted]
       no-key? [add-a-key]
       :else
       [:div {:style {:white-space :pre-wrap :word-break :break-word :color (when error? danger)}} text])]))

(defn- starter-prompts []
  [:div {:data-wc "ai-starter-prompts" :style {:display :flex :flex-direction :column :gap "8px"}}
   (for [p state/starter-prompts]
     ^{:key p}
     [:button {:type :button :on-click #(flow/dispatch ::state/submit p)
               :style {:text-align :left :padding "10px 12px" :border (str "1px solid " border) :border-radius "8px"
                       :background bg :color fg :cursor :pointer :font "inherit"}}
      p])
   [:button {:type :button :on-click #(flow/dispatch ::state/dismiss-starter-prompts)
             :style {:align-self :flex-start :border :none :background :transparent :color fg-subtle :cursor :pointer :font "inherit"
                     :padding "4px 0"}}
    "Hide examples"]])

(defn- empty-state []
  [:div {:data-wc "ai-chat-empty" :style {:display :flex :flex-direction :column :gap "16px" :padding "24px 16px"}}
   [:div {:style {:display :flex :flex-direction :column :align-items :center :gap "8px" :color fg-subtle :text-align :center}}
    [icon {:icon :ask-ai-outline-20 :width 32 :height 32}]
    [:div "Ask the agent about your boards, or to change them."]]
   (cond
     (<sub ::state/setup?) [add-a-key]
     (<sub ::state/show-starter-prompts?)
     [starter-prompts]
     :else
     [:button {:type :button :on-click #(flow/dispatch ::state/undismiss-starter-prompts)
               :style {:align-self :center :border :none :background :transparent :color fg-subtle :cursor :pointer :font "inherit"
                       :text-decoration :underline}}
      "Un-hide starter prompts"])])

(defn- messages-list []
  (let [messages (<sub ::state/messages)
        in-turn? (<sub ::state/in-turn?)
        confirm (<sub ::state/confirm)
        el (react/use-ref nil)]
    ;; Newest at the bottom.
    (react/use-effect
     (fn []
       (when-let [^js e (.-current el)] (set! (.-scrollTop e) (.-scrollHeight e)))
       js/undefined)
     #js [(count messages) in-turn?])
    [:div {:ref #(set! (.-current el) %) :data-wc "ai-chat-messages" :role :log :aria-live :polite
           :style {:flex 1 :overflow-y :auto :padding "16px" :display :flex :flex-direction :column :gap "16px"}}
     (if (empty? messages)
       [empty-state]
       (for [[i m] (map-indexed vector messages)]
         ^{:key i} [message m]))
     (when in-turn?
       [:div {:data-wc "ai-chat-thinking" :style {:color fg-subtle}} (if confirm "Waiting for your answer…" "Thinking…")])]))

;; ---------------------------------------------------------------------------
;; "Delete items?"

(defn- confirm-dialog
  "The agent waits for the person: Deny, Always Allow, or the delete. No
  answer before the deadline (20 s) answers for them. Original: Nkg/zlg, with
  v3g's body."
  [{:keys [title explanation items count confirm-label deadline]}]
  (let [answer! (fn [a] (flow/dispatch ::state/answer-confirm a))
        deny-ref (react/use-ref nil)]
    (react/use-effect
     (fn []
       (some-> (.-current deny-ref) .focus)
       (let [t (js/setTimeout #(answer! {:approve? false :timeout? true}) (max 0 (- deadline (js/Date.now))))]
         #(js/clearTimeout t)))
     #js [deadline])
    [:div {:style {:position :fixed :inset 0 :z-index 1100}}
     [dialog/dialog {:on-close #(answer! {:approve? false}) :aria-labelledby "mcp-confirm-title"}
      [:div {:data-wc "mcp-confirm"
             :style {:width "420px" :max-width "100%" :background bg :color fg :border-radius "12px" :padding "20px"
                     :box-shadow "0 8px 32px rgba(15,18,21,.2)" :font-size "14px" :line-height "20px"
                     :font-family "Dinsical,system-ui,sans-serif"}}
       [:div {:style {:display :flex :align-items :center :gap "8px" :margin-bottom "12px"}}
        [icon {:icon :ask-ai-outline-20 :width 28 :height 28}]
        [:h2 {:id "mcp-confirm-title" :style {:margin 0 :font-size "16px" :font-weight 600}} title]]
       [:div {:style {:margin-bottom "16px"}}
        (when explanation [:div {:style {:font-style :italic :margin-bottom "8px"}} explanation])
        [:div (str "This will delete " count (if (= 1 count) " item:" " items:"))]
        [:ul {:data-wc "mcp-confirm-items" :style {:margin "6px 0" :padding-left "20px"}}
         (for [[i {:keys [label]}] (map-indexed vector (take 5 items))]
           ^{:key i} [:li label])]
        (when (> (clojure.core/count items) 5)
          (let [more (drop 5 items)]
            [:div {:style {:color fg-subtle}}
             (str "+ " (clojure.core/count more) " more: " (str/join ", " (map :label more)))]))
        [:div {:style {:margin-top "8px"}} "This can be undone."]]
       [:div {:style {:display :flex :gap "8px" :justify-content :flex-end}}
        [button/styled-button {:variant :secondary :tint :neutral :data-wc "mcp-deny" :ref #(set! (.-current deny-ref) %)
                               :on-click #(answer! {:approve? false})}
         "Deny"]
        [button/flat-button {:data-wc "mcp-always-allow" :on-click #(answer! {:approve? true :always? true})} "Always Allow"]
        [button/styled-button {:variant :primary :tint :red :data-wc "mcp-confirm-button" :on-click #(answer! {:approve? true})}
         confirm-label]]]]]))

;; ---------------------------------------------------------------------------
;; The input

(defn- attachments []
  (let [as (<sub ::state/attachments)]
    (when (seq as)
      [:div {:data-wc "ai-attachments" :style {:display :flex :gap "8px" :overflow-x :auto :padding "0 0 8px"}}
       (for [{:keys [id status name] :as a} as]
         ^{:key id}
         [:div {:data-wc "ai-attachment" :data-status (cljs.core/name status)
                :style {:position :relative :flex-shrink 0 :width "56px" :height "56px" :border-radius "8px" :overflow :hidden
                        :border (str "1px solid " border) :background-color bg-subtle :background-size :cover
                        :background-position :center
                        :background-image (when (= :ready status) (str "url(" (image-url a) ")"))}
                :title name}
          (when (= :loading status)
            [:div {:style {:position :absolute :inset 0 :display :flex :align-items :center :justify-content :center
                           :color fg-subtle :font-size "11px"}}
             "…"])
          [tooltip {:tooltip "Remove image" :alignment :top :distance 4}
           [:button {:type :button :aria-label "Remove attachment" :on-click #(flow/dispatch ::state/remove-attachment id)
                     :style {:position :absolute :top "2px" :right "2px" :width "18px" :height "18px" :border-radius "9px"
                             :border :none :padding 0 :display :flex :align-items :center :justify-content :center :cursor :pointer
                             :background "rgba(0,0,0,.55)" :color "#fff"}}
            [icon {:icon :close-20 :width 14 :height 14}]]]])])))

(defn- model-picker []
  (let [models (<sub ::state/models)
        model (<sub ::state/model)]
    (when (> (count models) 1)
      ;; The original's select, without its fill in the composer's corner.
      [select/select {:value (or model "") :aria {:aria-label "Model" :data-wc "ai-model"} :style {:max-width "160px"}
                      :field-class (css :background-color "#0000" :box-shadow :none :color (v :fg-subtle))
                      :options (for [{:keys [id label]} models] {:value id :label label})
                      :on-change #(flow/dispatch ::state/set-model %)}])))

(defn- image-files [^js list]
  (filterv #(.startsWith (.-type ^js %) "image/") (array-seq list)))

(defn- create-context
  "Where the agent puts what it makes, after \"Ask agent...\" from a folder.
  Original: the chat's create context (create-context-parent-id)."
  []
  (when-let [parent-id (<sub ::state/create-parent-id)]
    (let [item (<sub :items.state/item parent-id)
          title (or (not-empty (str (items.model/item-label item))) "this folder")]
      [:div {:data-wc "ai-create-context"
             :style {:display :flex :align-items :center :gap "6px" :margin-bottom "8px" :font-size "12px" :color fg-subtle}}
       [:span {:style {:flex 1 :min-width 0 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}}
        (str "New files go in " title)]
       [:button {:type :button :aria-label "Remove" :on-click #(flow/dispatch ::state/clear-create-context)
                 :style {:border :none :background :transparent :padding 0 :cursor :pointer :color fg-subtle :display :flex}}
        [icon {:icon :close-20 :width 14 :height 14}]]])))

(defn- composer []
  (let [in-turn? (<sub ::state/in-turn?)
        uploading? (<sub ::state/uploading?)
        has-images? (seq (<sub ::state/attachments))
        [value set-value] (react/use-state "")
        ta (react/use-ref nil)
        file-input (react/use-ref nil)
        highlighted? (<sub ::state/input-highlighted?)
        focus (<sub ::state/focus-input)
        can-send? (and (or (seq (.trim value)) has-images?) (not in-turn?) (not uploading?))
        send! (fn []
                (when can-send?
                  (flow/dispatch ::state/submit value)
                  (set-value "")))]
    ;; Focus on open, and when "Ask agent..." asks for the input.
    (react/use-effect (fn [] (some-> (.-current ta) .focus) js/undefined) #js [(str focus)])
    ;; The highlight fades. Original: highlight-input, clear-input-highlight.
    (react/use-effect (fn []
                        (when highlighted?
                          (let [t (js/setTimeout #(flow/dispatch ::state/clear-input-highlight) 1500)]
                            #(js/clearTimeout t))))
                      #js [highlighted?])
    [:div {:style {:padding "12px 16px 16px" :flex-shrink 0 :border-top (str "1px solid " border)}}
     [create-context]
     [:div {:data-wc "ai-chat-composer" :data-highlighted (when highlighted? "true")
            :style {:border (str "1px solid " (if highlighted? "oklch(60% 0.1061 184)" border)) :border-radius "10px" :padding "8px"
                    :background bg :transition "border-color .3s, box-shadow .3s"
                    :box-shadow (when highlighted? "0 0 0 3px oklch(60% 0.1061 184 / .25)")}}
      [attachments]
      [:div {:style {:display :flex :align-items :flex-end :gap "8px"}}
       [:textarea {:ref #(set! (.-current ta) %) :data-wc "ai-chat-input" :aria-label "Ask Boards agent…" :placeholder "Ask Boards agent…"
                   :rows (min 8 (inc (count (re-seq #"\n" value)))) :value value
                   :style {:flex 1 :resize :none :border :none :outline :none :background :transparent :color fg :font "inherit"
                           :line-height "20px" :max-height "160px"}
                   :on-change #(set-value (.. % -target -value))
                   :on-paste (fn [^js e]
                               (let [files (image-files (.. e -clipboardData -files))]
                                 (when (seq files)
                                   (.preventDefault e)
                                   (flow/dispatch ::state/add-files files))))
                   :on-key-down (fn [^js e]
                                  (when (and (= "Enter" (.-key e)) (not (.. e -nativeEvent -isComposing))
                                             ;; The Agent preference: ⌘/Ctrl+Enter sends, or Enter (Shift+Enter is a new line).
                                             (if (flow/sub @flow/app-db ::state/submit-with-defmod-enter?)
                                               (or (.-metaKey e) (.-ctrlKey e))
                                               (not (.-shiftKey e))))
                                    (.preventDefault e)
                                    (send!)))}]]
      [:div {:style {:display :flex :align-items :center :gap "4px" :margin-top "6px"}}
       [:input {:ref #(set! (.-current file-input) %) :type :file :multiple true :data-wc "ai-chat-file"
                :accept "image/jpeg,image/png,image/gif,image/webp,image/svg+xml,image/avif"
                :style {:position :absolute :clip-path "inset(50%)" :width "1px" :height "1px"}
                :on-change (fn [^js e]
                             (let [files (vec (array-seq (.. e -target -files)))]
                               (when (seq files) (flow/dispatch ::state/add-files files))
                               (set! (.. e -target -value) "")))}]
       [icon-button {:label "Attach image" :data-wc "ai-chat-attach" :disabled? in-turn?
                     :on-click #(some-> (.-current file-input) .click)}
        :image-outline-20]
       [model-picker]
       [:div {:style {:flex 1}}]
       (if in-turn?
         [icon-button {:label "Stop" :data-wc "ai-chat-stop" :on-click #(flow/dispatch ::state/stop)} :stop-20]
         [button/styled-button {:variant :primary :tint :purple :size :s :data-wc "ai-chat-send" :aria {:label "Send"}
                                :disabled? (not can-send?) :on-click send!}
          "Send"])]]]))

(defn- resize-handle []
  [:div {:data-wc "ai-chat-resize" :title "Drag to resize"
         :style {:position :absolute :left "-3px" :top 0 :bottom 0 :width "6px" :cursor "col-resize" :z-index 1}
         :on-double-click #(flow/dispatch ::state/reset-sidebar-width)
         :on-mouse-down (fn [^js e]
                          (.preventDefault e)
                          (flow/dispatch ::state/set-resizing true)
                          (let [move (fn [^js ev] (flow/dispatch ::state/set-sidebar-width (- js/window.innerWidth (.-clientX ev))))
                                up (atom nil)]
                            (reset! up (fn []
                                         (js/document.removeEventListener "mousemove" move)
                                         (js/document.removeEventListener "mouseup" @up)
                                         (flow/dispatch ::state/set-resizing false)))
                            (js/document.addEventListener "mousemove" move)
                            (js/document.addEventListener "mouseup" @up)))}])

(defn- drop-overlay []
  [:div {:data-wc "ai-chat-drop"
         :style {:position :absolute :inset "8px" :background "rgba(124,92,255,.08)" :border "2px dashed rgba(124,92,255,.6)"
                 :border-radius "12px" :color fg :display :flex :align-items :center :justify-content :center :z-index 3
                 :pointer-events :none :font-weight 600}}
   "Drop image to attach"])

(defn- files-dragged? [^js e]
  (some #(= "Files" %) (array-seq (.. e -dataTransfer -types))))

(defn panel
  "The sidebar, on the right of the page while the chat is open (it takes its
  width from the page: app.pane.layout.views pads the content for it).
  Original: Rog."
  []
  (r/with-let [dragging (r/atom 0)]
    (when (and (<sub ::state/available?) (<sub ::state/open?))
      (let [fullscreen? (<sub ::state/fullscreen?)
            width (<sub ::state/sidebar-width)
            confirm (<sub ::state/confirm)]
        [:aside {:role :complementary :aria-label "Agent" :data-wc "ai-sidebar"
                 :on-key-down (fn [^js e] (when (and (= "Escape" (.-key e)) (not (.-defaultPrevented e)) (not confirm) (not @viewing))
                                            (flow/dispatch ::state/set-open false)))
                 :on-drag-enter (fn [^js e] (when (files-dragged? e) (.preventDefault e) (swap! dragging inc)))
                 :on-drag-over (fn [^js e] (when (files-dragged? e) (.preventDefault e)))
                 :on-drag-leave (fn [^js e] (when (files-dragged? e) (swap! dragging #(max 0 (dec %)))))
                 :on-drop (fn [^js e]
                            (when (files-dragged? e)
                              (.preventDefault e)
                              (.stopPropagation e)
                              (reset! dragging 0)
                              (let [files (vec (array-seq (.. e -dataTransfer -files)))]
                                (when (seq files) (flow/dispatch ::state/add-files files)))))
                 :style (merge {:position :fixed :top 0 :right 0 :bottom 0 :z-index 997 :display :flex :flex-direction :column
                                :background bg :color fg :border-left (str "1px solid " border) :font-size "14px" :line-height "20px"
                                :font-family "Dinsical,system-ui,sans-serif"
                                :box-shadow "-2px 0 12px rgba(15,18,21,.08)"}
                               (if fullscreen? {:left 0} {:width (str width "px")}))}
         (when-not fullscreen? [resize-handle])
         [header]
         [:f> messages-list]
         [:f> composer]
         (when (pos? @dragging) [drop-overlay])
         (when confirm [:f> confirm-dialog confirm])
         [image-view]]))))

(defn- sidebar* []
  (let [w (<sub :workspace.state.get/active-workspace-id)
        open? (and (<sub ::state/available?) (<sub ::state/open?))]
    ;; The workspace's chats, read when the panel first opens there.
    (react/use-effect (fn [] (when open? (flow/dispatch ::state/load-chat)) js/undefined) #js [(str w) open?])
    [panel]))

(defn sidebar
  "The panel, with the open workspace's chats."
  []
  [:f> sidebar*])
