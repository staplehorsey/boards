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
            [common.elevated :as elevated]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [items.model]
            [items.state]
            [red.react :as react]
            [reagent.core :as r]
            [settings.layout :as l]
            [uni.flow :as flow :refer [<sub]]
            [workspace.settings.state]
            [workspace.state.get]))

(def ^:private ui-15-medium
  "The original's 15px medium text (us-86e79ae0)."
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0"))

(def ^:private ui-14
  "The original's 14px body text (us-f3b60761)."
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4 "us-f3b60761"))

(def ^:private ellipsis (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap "us-dae0b73e us-7abbff65 us-bc32e561"))

(defn- icon-button
  "A header button: a 48px square, purple on hover. Original: Kog."
  [{:keys [label on-click data-wc disabled?]} icon-name]
  [tooltip {:tooltip label :alignment :bottom}
   [button/button {:aria-label label :on-click on-click :data-wc data-wc :disabled? disabled?
                   :class (cx (css :align-items :center :display :flex :width "48px" :height "48px" :justify-content :center
                                   :transition :color :transition-duration ".2s" :transition-timing-function "cubic-bezier(.4,0,.2,1)"
                                   "us-71accffd us-5d352f8e us-31d0fb16")
                              (if disabled? (css :cursor :default :color (v :fg-subtlest)) (css :cursor :pointer :color (v :fg-base)))
                              (when-not disabled? [(css "&:hover" {:color (v :fg-accent-purple)})]))}
    [icon {:icon icon-name}]]])

(defn- round-button
  "The input's small round buttons (attach, remove). Original: chg's 26px button."
  [{:keys [label on-click data-wc disabled?]} icon-name]
  [tooltip {:tooltip label :alignment :right :distance 4 :disabled? disabled?}
   [button/button {:aria-label label :on-click on-click :data-wc data-wc :disabled? disabled?
                   :class (cx (css :display :flex :align-items :center :justify-content :center :width "26px" :height "26px"
                                   :border-radius "13px")
                              (if disabled?
                                (css :cursor :default :color (v :fg-subtlest))
                                (cx (css :cursor :pointer :color (v :fg-subtler)) [(css "&:hover" {:color (v :fg-base)})])))}
    [icon {:icon icon-name}]]])

(defn- image-url [{:keys [media-type data]}] (str "data:" media-type ";base64," data))

;; The image the person clicked, shown large. Original: Wgg.
(defonce ^:private viewing (r/atom nil))

(defn- image-view []
  (when-let [img @viewing]
    [:div {:class (css :position :fixed :inset 0 :z-index 2000)}
     [dialog/dialog {:on-close #(reset! viewing nil)}
      [:img {:data-wc "ai-image-view" :src (image-url img) :alt "attachment" :on-click #(reset! viewing nil)
             :class (css :max-width "95%" :max-height "500px" :border-radius "8px" :background-color (v :bg-base) :cursor :zoom-out)}]]]))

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

(defn- chat-row
  "A chat in the menu, the open one checked. Original: the menu's items (Flg, :checkmark-visible?)."
  [{:keys [title current? on-click]}]
  [button/button {:role :menuitem :data-wc "ai-chat-menu-item" :aria-current (when current? "true") :on-click on-click
                  :class (cx ui-14 (css :display :flex :align-items :center :gap "8px" :width "100%" :height "30px"
                                        :padding-inline "5px" :border-radius "3px" :color (v :fg-base-elevated) :cursor :pointer
                                        :text-align :start)
                             [(css "&:hover" {:background-color (v :bg-menu-hover-elevated)})])}
   [:span {:class (cx ellipsis (css :flex 1 :min-width 0))} title]
   (when current? [icon {:icon :check-2-20 :width 16 :height 16}])])

(defn- chat-menu [close!]
  (let [chats (<sub ::state/chats)
        current (<sub ::state/current-chat-id)
        messages (<sub ::state/messages)
        now (js/Date.now)
        by-group (group-by #(group-of now (:updated %)) chats)
        new? (and (nil? current) (empty? messages))]
    [elevated/elevated {}
     [:div {:role :menu :data-wc "ai-chat-menu"
            :class (css :position :absolute :top "44px" :left "8px" :right "8px" :max-height "400px" :overflow-y :auto :z-index 2
                        :padding "5px" :border-radius "3px" :background-color (v :bg-menu-elevated)
                        :border-color (v :border-base-elevated) :border-width "1px" :border-style :solid
                        :box-shadow "0 2px 12px #0000001f")}
      (doall
       (for [[k label] groups
             :let [rows (get by-group k)]
             :when (or (seq rows) (and (= k :today) (not new?)))]
         ^{:key k}
         [:div {:class (css :padding-block "4px")}
          ;; Original: Flg's group heading, 12px medium in fg-subtlest.
          [:div {:class (cx "us-07b906f9 us-387392d1" (css :padding-inline "5px" :padding-block "6px"))}
           label]
          (when (and (= k :today) (not new?))
            [chat-row {:title "New chat" :on-click #(do (close!) (flow/dispatch ::state/new-chat))}])
          (for [{:keys [chat-id title]} rows]
            ^{:key chat-id}
            [chat-row {:title (state/title-of title) :current? (= (str chat-id) (str current))
                       :on-click #(do (close!) (when-not (= (str chat-id) (str current)) (flow/dispatch ::state/open-chat chat-id)))}])]))]]))

(defn- header
  "The chat's title (a menu of the person's chats), New chat, Expand and
  Close. Original: Log (48px high, 16px in) with Ilg and Kog."
  []
  (r/with-let [menu? (r/atom false)]
    (let [title (<sub ::state/title)
          fullscreen? (<sub ::state/fullscreen?)
          messages (<sub ::state/messages)
          chats (<sub ::state/chats)
          close! #(reset! menu? false)]
      [:div {:class (css :align-items :center :display :flex :flex-shrink 0 :height "48px" :padding-left "16px" :position :relative)}
       [button/button {:aria-haspopup :menu :aria-expanded @menu? :disabled? (empty? chats)
                       :on-click #(swap! menu? not)
                       :class (cx ui-15-medium
                                  (css :flex 1 :min-width 0 :display :flex :align-items :center :gap "4px" :color (v :fg-base)
                                       :text-align :start)
                                  (if (seq chats) (css :cursor :pointer) (css :cursor :default)))}
        [:span {:data-wc "ai-chat-title" :class ellipsis} title]
        (when (seq chats) [icon {:icon :chevron-down-16 :width 16 :height 16 :class (css :color (v :fg-subtler))}])]
       (when @menu?
         [:<>
          [:div {:class (css :position :fixed :inset 0 :z-index 1) :on-click close!}]
          [chat-menu close!]])
       [:div {:class (css :align-items :center :display :flex)}
        (when (seq messages)
          [:<>
           [icon-button {:label "New chat" :data-wc "ai-chat-new" :on-click #(flow/dispatch ::state/new-chat)} :plus-16]
           [:div {:class (css :background-color (v :border-base) :height "16px" :width "1px" "us-c72b2fa2")}]])
        [icon-button {:label (if fullscreen? "Collapse chat" "Expand chat") :data-wc "ai-chat-fullscreen"
                      :on-click #(flow/dispatch ::state/set-fullscreen (not fullscreen?))}
         (if fullscreen? :collapse-16 :expand-16)]
        [icon-button {:label "Close chat" :data-wc "ai-chat-close" :on-click #(flow/dispatch ::state/set-open false)} :close-16]]])))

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
    [:div {:data-wc "ai-tool-call"
           :class (css :border-color (v :border-subtle) :border-width "1px" :border-style :solid :border-radius "6px" :overflow :hidden)}
     [button/button {:aria-expanded @open? :on-click #(swap! open? not)
                     :class (cx ui-14 (css :display :flex :align-items :center :gap "6px" :width "100%" :padding-block "6px"
                                           :padding-inline "8px" :cursor :pointer :text-align :start)
                                (if error (css :color (v :fg-accent-danger)) (css :color (v :fg-subtle))))}
      [icon {:icon (if error :close-16 :check-2-20) :width 16 :height 16}]
      [:span {:class (css :flex 1)} (str (if error "Couldn't use " "Used ") name)]
      [icon {:icon (if @open? :chevron-up-20 :chevron-down-16) :width 16 :height 16}]]
     (when @open?
       [:div {:class (cx ui-14 (css :padding-inline "8px" :padding-bottom "8px"))}
        [:div {:class (css :font-weight 500 :margin-bottom "2px")} "Arguments"]
        [:pre {:class (css :margin 0 :white-space :pre-wrap :word-break :break-word :font-size "12px" :max-height "200px" :overflow :auto)}
         (pretty input)]
        (when error
          [:<>
           [:div {:class (css :font-weight 500 :margin-top "6px" :margin-bottom "2px")} "Result"]
           [:div {:class (css :color (v :fg-accent-danger))} error]])])]))

(defn- message-images
  "The images of a question. Original: ehg."
  [images]
  [:div {:class (css :display :flex :flex-wrap :wrap :gap "6px" :justify-content :flex-end)}
   (for [[i img] (map-indexed vector images)]
     ^{:key i}
     [button/button {:aria-label "attachment" :data-wc "ai-message-image" :on-click #(reset! viewing img)
                     :class (css :padding 0 :border-color (v :border-subtle) :border-width "1px" :border-style :solid
                                 :border-radius "8px" :overflow :hidden :cursor :zoom-in :background-color (v :bg-base))}
      [:img {:src (image-url img) :alt "attachment" :class (css :display :block :max-width "160px" :max-height "100px")}]])])

(defn- credits-exhausted
  "Out of AI credits. Original: lhg."
  []
  (let [developers #(flow/dispatch :workspace.settings.state/open-settings :developers)
        tool-link (fn [label]
                    [:a {:href "#" :class (css :color (v :fg-accent-blue))
                         :on-click #(do (.preventDefault %) (developers))}
                     label])]
    [:div {:data-wc "ai-credits-exhausted"
           :class (cx ui-14 (css :display :flex :flex-direction :column :align-items :center :gap "8px" :margin-block "8px"))}
     [:div {:class (css :color (v :fg-accent-danger))} "You’ve used all of your AI credits."]
     [button/styled-button {:variant :primary :size :s :data-wc :ai-buy-credits
                            :on-click #(flow/dispatch :workspace.settings.state/open-settings :billing)}
      "Buy more credits"]
     [:div {:class (css :color (v :fg-subtle))} "or"]
     [:div {:class (css :color (v :fg-subtle) :text-align :center)}
      "Use Boards with " [tool-link "Claude"] ", " [tool-link "ChatGPT"] " or other " [tool-link "AI tools"]]]))

(defn- setup-card
  "How to turn the agent on, in the original's starter card (Fkg)."
  [title & children]
  (into [:div {:data-wc "ai-add-key"
               :class (css :max-width "360px" :margin-inline :auto :background-color (v :bg-subtler) :border-radius "6px" :padding "16px"
                           :display :flex :flex-direction :column :align-items :center :gap "12px" :text-align :center)}
         [:div {:class (cx ui-15-medium (css :color (v :fg-base)))} title]]
        children))

(def ^:private providers-line
  "Use a key from Anthropic, OpenRouter, OpenAI, Google Gemini, xAI or Mistral, or a model you run yourself (Ollama, LM Studio).")

(defn- add-a-key
  "AI keys may be added but none is yet: an admin adds the workspace's (Settings
  → AI); anyone adds their own (My AI) where the workspace allows it; a
  member who can't asks an admin."
  []
  (let [admin? (<sub :workspace.state.get/admin?)
        personal? (<sub ::state/personal-keys?)]
    [setup-card "Add an AI key to use the agent"
     [:div {:class (cx ui-14 (css :color (v :fg-subtle)))}
      (cond admin? providers-line
            personal? (str providers-line " Or ask an admin of this workspace to add one for everyone.")
            :else "Ask an admin of this workspace to add an AI key in Settings → AI.")]
     (when (or admin? personal?)
       [:div {:class (css :display :flex :gap "8px")}
        (when admin?
          [button/styled-button {:variant :primary :size :s :data-wc :ai-add-workspace-key
                                 :on-click #(flow/dispatch :workspace.settings.state/open-settings :ai)}
           "Add an AI key"])
        (when personal?
          [button/styled-button {:variant (if admin? :secondary :primary) :size :s :data-wc :ai-add-my-key
                                 :on-click #(flow/dispatch :workspace.settings.state/open-settings :my-ai)}
           "Add your own key"])])]))

(defn- no-ai
  "The server has no AI at all (no ANTHROPIC_API_KEY, and no AI_KEYS_SECRET
  for keys people bring): what turns it on, for whoever runs it."
  []
  (let [admin? (<sub :workspace.state.get/admin?)]
    [setup-card "AI isn't set up on this server"
     [:div {:data-wc "ai-no-server-key" :class (cx ui-14 (css :color (v :fg-subtle)))}
      (if admin?
        [:<>
         "To turn on the agent and AI ideas, whoever runs this server adds an Anthropic API key as "
         [:code "ANTHROPIC_API_KEY"]
         ", or sets "
         [:code "AI_KEYS_SECRET"]
         " so that you can add an AI key for the workspace in Settings → AI, and people their own in My AI."]
        "Ask an admin of this workspace to set up AI. Once the server allows it, you can also add your own key in Settings → My AI.")]
     [:a {:href "https://github.com/staplehorsey/boards/blob/main/docs/SERVER.md" :target "_blank" :rel "noopener noreferrer"
          :class (cx ui-14 (css :color (v :fg-accent-blue)))}
      "How to set up AI"]]))

(defn- message
  "A question (Zkg: a bubble on bg-subtle, 7px by 10px, at the right) or an
  answer (klg)."
  [{:keys [role text tool-calls error? images credits-exhausted? no-key?]}]
  (if (= :user role)
    [:div {:class (css :display :flex :flex-direction :column :align-items :flex-end :gap "6px")}
     (when (seq images) [message-images images])
     (when-not (= "" text)
       [:div {:data-wc "ai-message-user"
              :class (cx ui-14 (css :background-color (v :bg-subtle) :border-radius "8px" :padding-block "7px" :padding-inline "10px"
                                    :width "max(270px,73%)" :white-space :pre-wrap :word-break :break-word :color (v :fg-base)))}
        text])]
    [:div {:data-wc "ai-message-agent"
           :class (cx ui-14 (css :display :flex :flex-direction :column :gap "16px" :min-width 0 :padding-right "8px"))}
     (for [[i c] (map-indexed vector tool-calls)]
       ^{:key i} [tool-call c])
     (cond
       credits-exhausted? [credits-exhausted]
       no-key? [add-a-key]
       :else
       [:div {:class (cx (css :white-space :pre-wrap :word-break :break-word)
                         (if error? (css :color (v :fg-accent-danger)) (css :color (v :fg-base))))}
        text])]))

(defn- starter-prompts
  "\"Try it out\": the example prompts, with Hide. Original: Fkg with Ckg and Dkg."
  []
  [:div {:data-wc "ai-starter-prompts"
         :class (css :max-width "360px" :margin-block :auto :background-color (v :bg-subtler) :border-radius "6px" :padding "16px")}
   [:div {:class (css :display :flex :align-items :center :justify-content :space-between :margin-bottom "18px" :padding-inline "10px")}
    [:div {:class (cx ui-15-medium (css :color (v :fg-base)))} "Try it out"]
    [tooltip {:tooltip "Hide examples" :alignment :top :distance 10}
     [button/button {:aria-label "Hide examples" :on-click #(flow/dispatch ::state/dismiss-starter-prompts)
                     :class (cx (css :text-transform :uppercase :letter-spacing ".88px" :font-family "Dinsical,system-ui,sans-serif"
                                     :font-size "11px" :font-weight 700 :line-height 1 "us-5f20575c")
                                (css :color (v :fg-subtler) :cursor :pointer) [(css "&:hover" {:color (v :fg-subtle)})])}
      "Hide"]]]
   [:div {:class (css :display :flex :flex-direction :column :gap "4px")}
    (for [p state/starter-prompts]
      ^{:key p}
      [button/button {:on-click #(flow/dispatch ::state/submit p)
                      :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1
                                      "us-e5736bec")
                                 (css :border-radius "6px" :transition :background-color :transition-duration ".2s"
                                      :padding-inline "12px" :padding-block "8px" :display :flex :align-items :center
                                      :min-height "36px" :min-width 0 :width "100%" :text-align :start :cursor :pointer
                                      :color (v :fg-base))
                                 [(css "&:hover" {:background-color (v :bg-base)})])}
       p])]])

(defn- empty-state []
  [:div {:data-wc "ai-chat-empty"
         :class (css :display :flex :flex-direction :column :align-items :center :justify-content :center :gap "16px" :flex-grow 1
                     :padding-top "40px")}
   (cond
     (not (<sub ::state/enabled?)) [no-ai]
     (<sub ::state/setup?) [add-a-key]
     (<sub ::state/show-starter-prompts?)
     [starter-prompts]
     :else
     [:div {:class (cx ui-14 (css :display :flex :flex-direction :column :align-items :center :gap "8px" :color (v :fg-subtle)
                                  :text-align :center))}
      [icon {:icon :ask-ai-outline-20 :width 32 :height 32}]
      [:div "Ask the agent about your boards, or to change them."]
      [button/button {:on-click #(flow/dispatch ::state/undismiss-starter-prompts)
                      :class (cx (css :text-transform :uppercase :letter-spacing ".88px" :font-family "Dinsical,system-ui,sans-serif"
                                      :font-size "11px" :font-weight 700 :line-height 1 "us-5f20575c")
                                 (css :color (v :fg-subtler) :cursor :pointer) [(css "&:hover" {:color (v :fg-subtle)})])}
       "Un-hide starter prompts"]])])

(defn- messages-list
  "The messages, newest at the bottom. Original: nlg (an ol, 16px apart,
  16px in), or the empty state (Hkg)."
  []
  (let [messages (<sub ::state/messages)
        in-turn? (<sub ::state/in-turn?)
        confirm (<sub ::state/confirm)
        el (react/use-ref nil)]
    (react/use-effect
     (fn []
       (when-let [^js e (.-current el)] (set! (.-scrollTop e) (.-scrollHeight e)))
       js/undefined)
     #js [(count messages) in-turn?])
    [:div {:ref #(set! (.-current el) %) :data-wc "ai-chat-messages" :role :log :aria-live :polite
           :class (css :flex-grow 1 :min-height 0 :overflow-y :auto :padding "16px" :display :flex :flex-direction :column :gap "16px")}
     (if (empty? messages)
       [empty-state]
       (for [[i m] (map-indexed vector messages)]
         ^{:key i} [message m]))
     (when in-turn?
       [:div {:data-wc "ai-chat-thinking" :class (cx ui-14 (css :color (v :fg-subtle)))}
        (if confirm "Waiting for your answer…" "Thinking…")])]))

;; ---------------------------------------------------------------------------
;; "Delete items?"

(defn- confirm-dialog
  "The agent waits for the person: Deny, Always Allow, or the delete. No
  answer before the deadline (20 s) answers for them. Original: Nkg/zlg, with
  v3g's body."
  [{:keys [title explanation items count confirm-label deadline]}]
  (let [answer! (fn [a] (flow/dispatch ::state/answer-confirm a))]
    (react/use-effect
     (fn []
       (some-> (js/document.querySelector "[data-wc=mcp-deny]") .focus)
       (let [t (js/setTimeout #(answer! {:approve? false :timeout? true}) (max 0 (- deadline (js/Date.now))))]
         #(js/clearTimeout t)))
     #js [deadline])
    [:div {:class (css :position :fixed :inset 0 :z-index 2000)}
     [l/prompt {:centered? true :on-close #(answer! {:approve? false}) :labelledby "mcp-confirm-title" :data-wc "mcp-confirm"
                :class (css :animation-duration ".1s" :color (v :fg-base) :margin "12px" :padding "32px" :max-width "480px")}
      [:div {:class (css :display :inline-flex :align-items :center :gap "8px" :margin-bottom "12px")}
       [icon {:icon :ai-outline-16 :width 28 :height 28 :color "var(--us-fg-accent-purple-4f1c4388)"}]
       [:h1 {:id "mcp-confirm-title"
             :class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "24px" :font-weight 700 :line-height 1.2 "us-d056ff45")}
        title]]
      [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 400 :line-height 1.4
                             "us-ebb68fdf")
                        (css :color (v :fg-subtle) :line-height 1.5 :margin-bottom "24px"))}
       (when explanation [:div {:class (css :font-style :italic :margin-bottom "8px")} explanation])
       [:div (str "This will delete " count (if (= 1 count) " item:" " items:"))]
       [:ul {:data-wc "mcp-confirm-items" :class (css :margin-block "6px" :padding-left "20px")}
        (for [[i {:keys [label]}] (map-indexed vector (take 5 items))]
          ^{:key i} [:li label])]
       (when (> (clojure.core/count items) 5)
         (let [more (drop 5 items)]
           [:div (str "+ " (clojure.core/count more) " more: " (str/join ", " (map :label more)))]))
       [:div {:class (css :margin-top "8px")} "This can be undone."]]
      [:div {:class (css :display :flex :justify-content :flex-end :gap "8px")}
       [button/styled-button {:variant :secondary :tint :neutral :size :m :data-wc "mcp-deny" :on-click #(answer! {:approve? false})}
        "Deny"]
       [button/flat-button {:size :m :data-wc "mcp-always-allow" :on-click #(answer! {:approve? true :always? true})} "Always Allow"]
       [button/styled-button {:variant :primary :tint :red :size :m :data-wc "mcp-confirm-button" :on-click #(answer! {:approve? true})}
        confirm-label]]]]))

;; ---------------------------------------------------------------------------
;; The input

(defn- attachments
  "The images to send. Original: bhg."
  []
  (let [as (<sub ::state/attachments)]
    (when (seq as)
      [:div {:data-wc "ai-attachments" :class (css :display :flex :gap "8px" :overflow-x :auto :padding-top "10px" :padding-inline "15px")}
       (for [{:keys [id status name] :as a} as]
         ^{:key id}
         [:div {:data-wc "ai-attachment" :data-status (cljs.core/name status) :title name
                :class (css :position :relative :flex-shrink 0 :width "56px" :height "56px" :border-radius "8px" :overflow :hidden
                            :border-color (v :border-subtle) :border-width "1px" :border-style :solid
                            :background-color (v :bg-subtle) :background-size :cover)
                ;; The picture itself: a data URL, only known here.
                :style (when (= :ready status) {:background-image (str "url(" (image-url a) ")") :background-position "center"})}
          (when (= :loading status)
            [:div {:class (cx ui-14 (css :position :absolute :inset 0 :display :flex :align-items :center :justify-content :center
                                         :color (v :fg-subtle)))}
             "…"])
          [:div {:class (css :position :absolute :top "2px" :right "2px")}
           [tooltip {:tooltip "Remove image" :alignment :top :distance 4}
            [button/button {:aria-label "Remove attachment" :on-click #(flow/dispatch ::state/remove-attachment id)
                            :class (css :width "18px" :height "18px" :border-radius "9px" :display :flex :align-items :center
                                        :justify-content :center :cursor :pointer :background-color (v :bg-scrim)
                                        :color (v :fg-base-elevated))}
             [icon {:icon :close-16 :width 12 :height 12}]]]]])])))

(defn- model-picker []
  (let [models (<sub ::state/models)
        model (<sub ::state/model)]
    (when (> (count models) 1)
      ;; The original's select, without its fill in the composer's corner.
      [select/select {:value (or model "") :aria {:aria-label "Model" :data-wc "ai-model"} :class (css :max-width "160px")
                      :field-class (css :background-color "#0000" :box-shadow :none :color (v :fg-subtle))
                      :options (for [{:keys [id label]} models] {:value id :label label})
                      ;; The input sits at the bottom of the page: the menu opens above it.
                      :menu-align {:x-align :left :y-align :top :y-outside? true :y-distance -6}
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
             :class (css :display :flex :align-items :center :gap "6px" :margin-bottom "8px" :font-size "12px" :color (v :fg-subtle))}
       [:span {:class (cx ellipsis (css :flex 1 :min-width 0))} (str "New files go in " title)]
       [button/button {:aria-label "Remove" :on-click #(flow/dispatch ::state/clear-create-context)
                       :class (cx (css :display :flex :cursor :pointer :color (v :fg-subtler)) [(css "&:hover" {:color (v :fg-base)})])}
        [icon {:icon :close-16 :width 12 :height 12}]]])))

(defn- composer
  "The input: a form on bg-input-rest (Bkg) with the attachments (bhg), the
  text (rkg) and the bottom row (Akg): attach (chg), the model, and send or
  stop (zkg, a 26px green button). Under it all, Pog's 8/16/16px padding."
  []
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
    [:div {:class (css :padding-top "8px" :padding-inline "16px" :padding-bottom "16px" :flex-shrink 0 :position :relative)}
     [create-context]
     [:form {:data-wc "ai-chat-composer" :data-highlighted (when highlighted? "true")
             :on-submit (fn [^js e] (.preventDefault e) (send!))
             :on-click #(some-> (.-current ta) .focus)
             :class (cx (css :display :flex :flex-direction :column :border-radius "8px" :padding-bottom "10px" :cursor :text)
                        (css :background-color (v :bg-input-rest) :box-shadow (v :shadow-subtler))
                        (css :transition "box-shadow .2s"))
             ;; "Ask agent..." points at the input: a ring in the original's highlight colour (otd's).
             :style (when highlighted? {:box-shadow "0 0 0 2px var(--us-bg-button-primary-alt-44098fd7)"})}
      [attachments]
      [:textarea {:ref #(set! (.-current ta) %) :data-wc "ai-chat-input" :aria-label "Ask Boards agent…" :placeholder "Ask Boards agent…"
                  :rows (min 8 (inc (count (re-seq #"\n" value)))) :value value
                  :class (cx ui-14 (css :resize :none :border-style :none :outline-style :none :background-color "#0000" :color (v :fg-base)
                                        :padding-top "10px" :padding-inline "15px" :padding-bottom "15px" :max-height "200px"))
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
                                   (send!)))}]
      [:div {:class (css :display :flex :align-items :center :justify-content :space-between :gap "4px" :width "100%"
                         :padding-inline "10px")}
       [:div {:class (css :display :flex :align-items :center :gap "4px" :min-width 0)}
        [:input {:ref #(set! (.-current file-input) %) :type :file :multiple true :data-wc "ai-chat-file"
                 :accept "image/jpeg,image/png,image/gif,image/webp,image/svg+xml,image/avif"
                 :class (css :position :absolute :clip-path "rect(0px 0px 0px 0px)")
                 :on-change (fn [^js e]
                              (let [files (vec (array-seq (.. e -target -files)))]
                                (when (seq files) (flow/dispatch ::state/add-files files))
                                (set! (.. e -target -value) "")))}]
        [round-button {:label "Attach image" :data-wc "ai-chat-attach" :disabled? in-turn?
                       :on-click #(do (.stopPropagation %) (some-> (.-current file-input) .click))}
         :image-outline-20]
        [model-picker]]
       (if in-turn?
         [button/styled-button {:variant :primary :tint :green :data-wc "ai-chat-stop" :aria {:label "Stop"}
                                :class "us-09e5a57a us-ee7f8558 us-3351eac8 us-2bb372b2"
                                :on-click #(flow/dispatch ::state/stop)}
          [button/button-icon :obj-square-fill-16]]
         [button/styled-button {:variant :primary :tint :green :data-wc "ai-chat-send" :aria {:label "Send"} :type :submit
                                :class "us-09e5a57a us-ee7f8558 us-3351eac8 us-2bb372b2"
                                :disabled? (not can-send?)}
          [button/button-icon :arrow-up-thin-16]])]]]))

(defn- resize-handle
  "Drag to resize, double-click for the default width. Original: rlg."
  []
  [:div {:data-wc "ai-chat-resize" :title "Drag to resize"
         :class (css :position :absolute :left "-4px" :top 0 :bottom 0 :width "8px" :cursor :ew-resize :z-index 1)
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

(defn- drop-overlay
  "Original: dhg."
  []
  [:div {:data-wc "ai-chat-drop"
         :class (cx ui-15-medium
                    (css :position :absolute :inset "8px" :background-color (v :gel-shade-subtle) :border-color (v :border-strong)
                         :border-width "1px" :border-style :dashed :border-radius "8px" :color (v :fg-base) :display :flex
                         :align-items :center :justify-content :center :z-index 100 :pointer-events :none))}
   "Drop image to attach"])

(defn- files-dragged? [^js e]
  (some #(= "Files" %) (array-seq (.. e -dataTransfer -types))))

(defn panel
  "The sidebar, on the right of the page while the chat is open (it takes its
  width from the page: app.pane.layout.views pads the content for it).
  Original: Rog (bg-page, a border-base line on its left)."
  []
  (r/with-let [dragging (r/atom 0)]
    (when (and (<sub ::state/available?) (<sub ::state/open?))
      (let [fullscreen? (<sub ::state/fullscreen?)
            width (<sub ::state/sidebar-width)
            confirm (<sub ::state/confirm)]
        [:aside {:role :complementary :aria-label "Agent" :data-wc "ai-sidebar" :data-fullscreen (when fullscreen? "true")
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
                 :class (cx ui-14
                            (css :position :fixed :top 0 :right 0 :bottom 0 :display :flex :flex-direction :column
                                 :background-color (v :bg-page) :color (v :fg-base))
                            (if fullscreen?
                              (css :left 0)
                              (css :border-left-color (v :border-base) :border-left-width "1px" :border-left-style :solid)))
                 ;; Above the navbar's floating buttons (996), below the settings page (999); the
                 ;; original's 100 sits in a layer of its own. The width is the person's.
                 :style (cond-> {:z-index 997} (not fullscreen?) (assoc :width (str width "px")))}
         (when-not fullscreen? [resize-handle])
         [header]
         [:div {:class (cx (css :display :flex :flex-direction :column :flex-grow 1 :min-height 0)
                           (when fullscreen? (css :margin-inline :auto :max-width "720px" :width "100%")))}
          [:f> messages-list]
          (when (<sub ::state/enabled?) [:f> composer])]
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
