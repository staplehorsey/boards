(ns ai.chat.views
  "The AI chat sidebar: a panel on the right of the page where the user talks
  to the agent. Original: ai.chat.views/ai-chat (Rog with its header Log, the
  empty state and starter prompts, the messages Hkg, the input Bkg, and the
  tool calls' \"Arguments\" and \"Result\"; main.js:296380-301300).
  What the panel offers: a header with the chat's name and the buttons New
  chat, Expand and Close chat; an empty state with example prompts (which can
  be hidden, \"Hide examples\", and brought back, \"Un-hide starter prompts\");
  the messages (the user's, the agent's, and the tool calls the agent made,
  each with its arguments); \"Thinking…\" while it works; and the input,
  \"Ask Boards agent…\", that sends on Enter and stops with Stop.
  Where the original's panel shows AI credits and attachments, a server run
  by its owner has neither: it answers while its ANTHROPIC_API_KEY lasts."
  (:require [ai.chat.state :as state]
            [common.button :as button]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [red.react :as react]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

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
                     :cursor :pointer :display :flex :align-items :center :justify-content :center :flex-shrink 0 :padding 0}}
    [icon {:icon icon-name}]]])

(defn- header []
  (let [title (<sub ::state/title)
        fullscreen? (<sub ::state/fullscreen?)
        messages (<sub ::state/messages)]
    [:div {:style {:display :flex :align-items :center :gap "4px" :padding "0 8px 0 16px" :height "48px" :flex-shrink 0
                   :border-bottom (str "1px solid " border)}}
     [:div {:data-wc "ai-chat-title"
            :style {:flex 1 :min-width 0 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap :font-weight 600}}
      title]
     (when (seq messages)
       [icon-button {:label "New chat" :data-wc "ai-chat-new" :on-click #(flow/dispatch ::state/new-chat)} :plus-20])
     [icon-button {:label (if fullscreen? "Collapse chat" "Expand chat") :data-wc "ai-chat-fullscreen"
                   :on-click #(flow/dispatch ::state/set-fullscreen (not fullscreen?))}
      (if fullscreen? :collapse-20 :expand-20)]
     [icon-button {:label "Close chat" :data-wc "ai-chat-close" :on-click #(flow/dispatch ::state/set-open false)} :close-20]]))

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

(defn- message [{:keys [role text tool-calls error?]}]
  (if (= :user role)
    [:div {:data-wc "ai-message-user" :style {:align-self :flex-end :max-width "85%" :background bg-subtle :border-radius "10px"
                                              :padding "8px 12px" :white-space :pre-wrap :word-break :break-word}}
     text]
    [:div {:data-wc "ai-message-agent" :style {:display :flex :flex-direction :column :gap "8px" :max-width "100%"}}
     (for [[i c] (map-indexed vector tool-calls)]
       ^{:key i} [tool-call c])
     [:div {:style {:white-space :pre-wrap :word-break :break-word :color (when error? danger)}} text]]))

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
   (if (<sub ::state/show-starter-prompts?)
     [starter-prompts]
     [:button {:type :button :on-click #(flow/dispatch ::state/undismiss-starter-prompts)
               :style {:align-self :center :border :none :background :transparent :color fg-subtle :cursor :pointer :font "inherit"
                       :text-decoration :underline}}
      "Un-hide starter prompts"])])

(defn- messages-list []
  (let [messages (<sub ::state/messages)
        in-turn? (<sub ::state/in-turn?)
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
       [:div {:data-wc "ai-chat-thinking" :style {:color fg-subtle}} "Thinking…"])]))

(defn- composer []
  (let [in-turn? (<sub ::state/in-turn?)
        [value set-value] (react/use-state "")
        ta (react/use-ref nil)
        send! (fn []
                (when (and (seq (.trim value)) (not in-turn?))
                  (flow/dispatch ::state/submit value)
                  (set-value "")))]
    ;; Focus on open.
    (react/use-effect (fn [] (some-> (.-current ta) .focus) js/undefined) #js [])
    [:div {:style {:padding "12px 16px 16px" :flex-shrink 0 :border-top (str "1px solid " border)}}
     [:div {:style {:display :flex :align-items :flex-end :gap "8px" :border (str "1px solid " border) :border-radius "10px"
                    :padding "8px" :background bg}}
      [:textarea {:ref #(set! (.-current ta) %) :data-wc "ai-chat-input" :aria-label "Ask Boards agent…" :placeholder "Ask Boards agent…"
                  :rows (min 8 (inc (count (re-seq #"\n" value)))) :value value
                  :style {:flex 1 :resize :none :border :none :outline :none :background :transparent :color fg :font "inherit"
                          :line-height "20px" :max-height "160px"}
                  :on-change #(set-value (.. % -target -value))
                  :on-key-down (fn [^js e]
                                 (when (and (= "Enter" (.-key e)) (not (.. e -nativeEvent -isComposing))
                                            ;; The Agent preference: ⌘/Ctrl+Enter sends, or Enter (Shift+Enter is a new line).
                                            (if (flow/sub @flow/app-db ::state/submit-with-defmod-enter?)
                                              (or (.-metaKey e) (.-ctrlKey e))
                                              (not (.-shiftKey e))))
                                   (.preventDefault e)
                                   (send!)))}]
      (if in-turn?
        [icon-button {:label "Stop" :data-wc "ai-chat-stop" :on-click #(flow/dispatch ::state/stop)} :stop-20]
        [button/styled-button {:variant :primary :tint :purple :size :s :data-wc "ai-chat-send" :aria {:label "Send"}
                               :disabled? (empty? (.trim value)) :on-click send!}
         "Send"])]]))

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

(defn panel
  "The sidebar, on the right of the page while the chat is open (it takes its
  width from the page: app.pane.layout.views pads the content for it).
  Original: Rog."
  []
  (when (and (<sub ::state/available?) (<sub ::state/open?))
    (let [fullscreen? (<sub ::state/fullscreen?)
          width (<sub ::state/sidebar-width)]
      [:aside {:role :complementary :aria-label "Agent" :data-wc "ai-sidebar"
               :on-key-down (fn [^js e] (when (and (= "Escape" (.-key e)) (not (.-defaultPrevented e)))
                                          (flow/dispatch ::state/set-open false)))
               :style (merge {:position :fixed :top 0 :right 0 :bottom 0 :z-index 1000 :display :flex :flex-direction :column
                              :background bg :color fg :border-left (str "1px solid " border) :font-size "14px" :line-height "20px"
                              :font-family "Dinsical,system-ui,sans-serif"
                              :box-shadow "-2px 0 12px rgba(15,18,21,.08)"}
                             (if fullscreen? {:left 0} {:width (str width "px")}))}
       (when-not fullscreen? [resize-handle])
       [header]
       [:f> messages-list]
       [:f> composer]])))

(defn sidebar
  "The panel, once the chat's saved conversation is read for the workspace."
  []
  (r/with-let [_ (flow/dispatch ::state/load-chat)]
    [panel]))
