(ns settings.ai.views
  "Bring your own AI: the settings dialog's AI tabs. \"AI\" (the workspace's
  key, which its admins set, and whether members may use their own) and \"My
  AI\" (the person's own key, for every workspace that allows it). Each picks
  a provider (Anthropic, OpenRouter, OpenAI, Google Gemini, xAI, Mistral, or
  an OpenAI-compatible server such as Ollama or LM Studio), takes the key
  (shown afterwards only by its last 4 characters), picks the model from the
  provider's list or by its id, and tests the connection
  (server/src/ai_keys.rs: ai.get-settings, ai.set-key, ai.remove-key,
  ai.set-policy, ai.list-provider-models, ai.test-connection). The key
  typed here stays in this form, never in the app's state, and is cleared
  once saved."
  (:require [ai.chat.state]
            [app.api :as api]
            [clojure.string :as str]
            [common.button :as button]
            [common.checkbox :refer [checkbox]]
            [common.fancy-input :refer [fancy-input]]
            [common.select :as select]
            [reagent.core :as r]
            [settings.layout :as l]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(defn- message-of [e] (or (get-in e [:body :message]) "Something went wrong."))

(def ^:private body-class
  "The settings' 14px body type. Original: us-f3b60761."
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4 "us-f3b60761"))

(defn- heading [text] [l/heading {:class (css :margin-top 0)} text])
(defn- hint [& children] (into [:div {:class (cx body-class (css :color (v :fg-subtle) :margin-bottom "12px"))}] children))
(defn- field
  "A labelled field of a form. Original: $W.sX over its field."
  [label & children]
  (into [:div {:class (css :margin-bottom "16px")} [l/field-label {} label]] children))

(defn- text-field
  "A text field: the original's fancy input at the forms' size."
  [{:keys [value on-change style] :as props}]
  [fancy-input (merge (dissoc props :value :on-change :style)
                      {:value (or value "") :size :s :container-style style
                       :on-change #(on-change (.. % -target -value))})])

(defn- saved-line
  "The key saved: provider, model and its last 4."
  [{:keys [provider-label model key-last4 has-key? base-url]}]
  [:div {:data-wc "ai-saved-key" :class body-class}
   (str/join " · " (remove nil? [provider-label model base-url
                                 (cond key-last4 (str "key ••••" key-last4)
                                       has-key? "key saved"
                                       :else "no key")]))])

(defn- key-form
  "Provider, address, key, model; Test connection and Save."
  [{:keys [scope workspace-id providers saved on-saved]}]
  (r/with-let [form (r/atom {:provider (or (:provider saved) "anthropic") :model (:model saved) :base-url (:base-url saved) :key ""})
               models (r/atom nil)
               status (r/atom nil)]
    (let [{:keys [provider model base-url key]} @form
          p (some #(when (= provider (:id %)) %) providers)
          same? (= provider (:provider saved))
          params (fn [] (cond-> {:workspace-id workspace-id :scope (name scope) :provider provider}
                          (not (str/blank? key)) (assoc :key (str/trim key))
                          (:base-url? p) (assoc :base-url base-url)
                          (not (str/blank? model)) (assoc :model (str/trim model))))
          busy! (fn [s] (reset! status s))
          load-models! #(do (busy! {:busy "Loading models…"})
                            (-> (api/call! "ai.list-provider-models" (params))
                                (.then (fn [{listed :models}] (reset! models listed) (busy! nil)))
                                (.catch (fn [e] (busy! {:error (message-of e)})))))
          test! #(do (busy! {:busy "Testing…"})
                     (-> (api/call! "ai.test-connection" (params))
                         (.then (fn [{:keys [ok error model]}]
                                  (busy! (if ok {:ok (str "Connected: " model " answered.")} {:error error}))))
                         (.catch (fn [e] (busy! {:error (message-of e)})))))
          save! #(do (busy! {:busy "Saving…"})
                     (-> (api/call! "ai.set-key" (params))
                         (.then (fn [_]
                                  ;; The key leaves the form once saved.
                                  (swap! form assoc :key "")
                                  (busy! {:ok "Saved."})
                                  (on-saved)))
                         (.catch (fn [e] (busy! {:error (message-of e)})))))]
      [:div {:data-wc (str "ai-key-form-" (name scope))}
       [field "Provider"
        [select/select {:value provider :aria {:aria-label "Provider"}
                        :options (for [{:keys [id label]} providers] {:value id :label label})
                        :on-change #(do (reset! models nil) (swap! form assoc :provider % :model nil))}]]
       (when (:base-url? p)
         [field "Server address"
          [text-field {:type :url :value base-url :placeholder "http://localhost:11434/v1" :aria-label "Server address"
                       :on-change #(swap! form assoc :base-url %)}]])
       [field (if (:key-required? p) "API key" "API key (if the server asks for one)")
        [text-field {:type :password :value key :auto-complete "off" :aria-label "API key"
                     :placeholder (if (and same? (:has-key? saved)) (str "Saved (••••" (:key-last4 saved) "): leave empty to keep it") "Paste the key")
                     :on-change #(swap! form assoc :key %)}]]
       [field "Model"
        [:div {:class (css :display :flex :gap "8px")}
         (if (seq @models)
           [select/select {:value (or model "") :aria {:aria-label "Model"} :style {:flex 1}
                           :options (into [{:value "" :label (if-let [d (:default-model p)] (str "Default (" d ")") "Pick a model")}]
                                          (for [{:keys [id label]} @models] {:value id :label label}))
                           :on-change #(swap! form assoc :model %)}]
           [text-field {:type :text :value model :aria-label "Model id" :style {:flex 1}
                        :placeholder (or (some->> (:default-model p) (str "Default: ")) "The model's id")
                        :on-change #(swap! form assoc :model %)}])
         [button/styled-button {:variant :secondary :size :s :data-wc :ai-load-models :on-click load-models!} "Load models"]]]
       (when (seq @models)
         [:button {:type :button :on-click #(reset! models nil)
                   :class (cx body-class (css :color (v :fg-accent-blue) :cursor :pointer :margin-bottom "16px"))}
          "Type a model id instead"])
       [:div {:class (css :display :flex :gap "8px" :align-items :center)}
        [button/styled-button {:variant :secondary :size :s :data-wc :ai-test-connection :on-click test!} "Test connection"]
        [button/styled-button {:variant :primary :size :s :data-wc :ai-save-key :on-click save!} "Save"]
        (when-let [{:keys [busy ok error]} @status]
          [:span {:role (when error :alert) :data-wc :ai-key-status
                  :class (cx body-class (if error (css :color (v :fg-accent-danger)) (css :color (v :fg-subtle))))}
           (or busy ok error)])]])))

(defn- policy-switch
  "Original: the original's checkbox ($W.Efe) with its words. It changes at
  once, as the original's does: it shows what was asked until the requests
  (sent one at a time, in the order of the clicks) are done and the settings
  read again agree. It used to show the old value until then, so a click in
  between asked for the same value again."
  [workspace-id allow? on-change]
  (r/with-let [wanted (r/atom nil)
               pending (r/atom 0)
               queue (atom (js/Promise.resolve nil))]
    (when (and (zero? @pending) (= @wanted (boolean allow?))) (reset! wanted nil))
    [:div {:class (css :margin-bottom "16px")}
     [checkbox {:checked? (if (some? @wanted) @wanted (boolean allow?)) :data-wc :ai-allow-personal
                :on-change (fn [on?]
                             (reset! wanted on?)
                             (swap! pending inc)
                             (swap! queue
                                    (fn [p]
                                      (-> p
                                          (.then #(api/call! "ai.set-policy" {:workspace-id workspace-id :allow-personal on?}))
                                          (.catch #(reset! wanted nil))
                                          (.finally (fn [] (when (zero? (swap! pending dec)) (on-change))))))))}
      "Members may use their own AI keys"]]))

(defn page
  "The AI tab: `scope` :workspace (\"AI\") or :personal (\"My AI\")."
  [scope]
  (r/with-let [data (r/atom nil)
               providers (r/atom [])
               version (r/atom 0)
               load! (fn []
                       (when-let [w (flow/sub @flow/app-db :workspace.state.get/active-workspace-id)]
                         (-> (api/call! "ai.get-settings" {:workspace-id w})
                             (.then #(do (reset! data %) (swap! version inc)))
                             (.catch (fn [_] nil)))
                         ;; The agent panel's models follow the key in use.
                         (flow/dispatch :ai.chat.state/load-models)))
               _ (do (load!)
                     (-> (api/call! "ai.providers" {}) (.then #(reset! providers (:providers %))) (.catch (fn [_] nil))))]
    (let [w (<sub :workspace.state.get/active-workspace-id)
          {:keys [admin? allow-personal? using] byo? :byo? :as s} @data
          saved (get s (if (= :workspace scope) :workspace :personal))
          can-edit? (or (= :personal scope) admin?)]
      [:div {:data-wc (str "ai-settings-" (name scope)) :class (css :max-width "600px")}
       [heading (if (= :workspace scope) "Workspace AI key" "Your own AI key")]
       [hint (if (= :workspace scope)
               "The agent and ideas use this key for everyone in the workspace (unless members use their own), instead of the server's AI credits."
               "The agent and ideas use your key in every workspace that allows it. Turns on your own key spend no AI credits.")]
       (cond
         (nil? s) nil
         (not byo?) [hint "This server can't keep AI keys (its administrator hasn't set AI_KEYS_SECRET)."]
         :else
         [:<>
          (when using
            [:div {:data-wc "ai-using" :class (cx body-class (css :margin-bottom "12px"))}
             "In use here: " [:b (case (:source using) "personal" "your own key" "workspace" "the workspace's key" "the server's AI")]
             (str " (" (:provider-label using) ", " (:model using) ")")])
          (when (and (= :personal scope) (false? allow-personal?))
            [hint "This workspace's admins require its own key: yours isn't used here."])
          (when (and (= :workspace scope) admin?)
            [policy-switch w allow-personal? load!])
          (when saved
            [:div {:class (css :display :flex :gap "12px" :align-items :center :margin-bottom "12px")}
             [saved-line saved]
             (when can-edit?
               [button/styled-button {:variant :flat :size :s :data-wc :ai-remove-key
                                      :on-click #(-> (api/call! "ai.remove-key" {:workspace-id w :scope (name scope)})
                                                     (.then load!) (.catch (fn [_] nil)))}
                "Remove"])])
          (if can-edit?
            (when (seq @providers)
              ^{:key (str @version)}
              [key-form {:scope scope :workspace-id w :providers @providers :saved saved :on-saved load!}])
            [hint "Only admins can change the workspace's key."])])])))
