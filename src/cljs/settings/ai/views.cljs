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
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def ^:private danger "var(--us-fg-accent-danger-b6a01cf0)")
(def ^:private border "var(--us-border-base-1a2a8605)")
(def ^:private input-style {:padding "7px 9px" :border (str "1px solid " border) :border-radius "6px" :font "inherit"
                            :background :transparent :color :inherit :min-width 0})

(defn- message-of [e] (or (get-in e [:body :message]) "Something went wrong."))

(defn- heading [text] [:div {:style {:font-weight 600 :font-size "15px" :margin "0 0 6px"}} text])
(defn- hint [& children] (into [:div {:style {:color fg-subtle :font-size "13px" :margin-bottom "12px"}}] children))
(defn- field [label & children]
  (into [:label {:style {:display :flex :flex-direction :column :gap "4px" :margin-bottom "10px" :font-size "13px"}}
         [:span {:style {:font-weight 500}} label]]
        children))

(defn- saved-line
  "The key saved: provider, model and its last 4."
  [{:keys [provider-label model key-last4 has-key? base-url]}]
  [:div {:data-wc "ai-saved-key" :style {:font-size "13px"}}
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
        (into [:select {:value provider :aria-label "Provider" :style input-style
                        :on-change #(do (reset! models nil) (swap! form assoc :provider (.. % -target -value) :model nil))}]
              (for [{:keys [id label]} providers] [:option {:key id :value id} label]))]
       (when (:base-url? p)
         [field "Server address"
          [:input {:type :url :value (or base-url "") :placeholder "http://localhost:11434/v1" :aria-label "Server address"
                   :style input-style :on-change #(swap! form assoc :base-url (.. % -target -value))}]])
       [field (if (:key-required? p) "API key" "API key (if the server asks for one)")
        [:input {:type :password :value key :auto-complete "off" :aria-label "API key" :style input-style
                 :placeholder (if (and same? (:has-key? saved)) (str "Saved (••••" (:key-last4 saved) "): leave empty to keep it") "Paste the key")
                 :on-change #(swap! form assoc :key (.. % -target -value))}]]
       [field "Model"
        [:div {:style {:display :flex :gap "8px"}}
         (if (seq @models)
           (into [:select {:value (or model "") :aria-label "Model" :style (assoc input-style :flex 1)
                           :on-change #(swap! form assoc :model (.. % -target -value))}
                  [:option {:value ""} (if-let [d (:default-model p)] (str "Default (" d ")") "Pick a model")]]
                 (for [{:keys [id label]} @models] [:option {:key id :value id} label]))
           [:input {:type :text :value (or model "") :aria-label "Model id" :style (assoc input-style :flex 1)
                    :placeholder (or (some->> (:default-model p) (str "Default: ")) "The model's id")
                    :on-change #(swap! form assoc :model (.. % -target -value))}])
         [button/styled-button {:variant :secondary :size :s :data-wc :ai-load-models :on-click load-models!} "Load models"]]]
       (when (seq @models)
         [:button {:type :button :on-click #(reset! models nil)
                   :style {:border :none :background :transparent :color fg-subtle :cursor :pointer :font "inherit" :padding 0
                           :font-size "12px" :text-decoration :underline :margin "-6px 0 10px"}}
          "Type a model id instead"])
       [:div {:style {:display :flex :gap "8px" :align-items :center}}
        [button/styled-button {:variant :secondary :size :s :data-wc :ai-test-connection :on-click test!} "Test connection"]
        [button/styled-button {:variant :primary :size :s :data-wc :ai-save-key :on-click save!} "Save"]
        (when-let [{:keys [busy ok error]} @status]
          [:span {:role (when error :alert) :data-wc :ai-key-status
                  :style {:font-size "13px" :color (if error danger fg-subtle)}}
           (or busy ok error)])]])))

(defn- policy-switch [workspace-id allow? on-change]
  [:label {:style {:display :flex :gap "8px" :align-items :center :font-size "13px" :margin "8px 0 16px"}}
   [:input {:type :checkbox :checked (boolean allow?) :data-wc :ai-allow-personal
            :on-change #(-> (api/call! "ai.set-policy" {:workspace-id workspace-id :allow-personal (.. % -target -checked)})
                            (.then on-change) (.catch (fn [_] nil)))}]
   "Members may use their own AI keys"])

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
      [:div {:data-wc (str "ai-settings-" (name scope)) :style {:max-width "560px"}}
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
            [:div {:data-wc "ai-using" :style {:font-size "13px" :margin-bottom "12px"}}
             "In use here: " [:b (case (:source using) "personal" "your own key" "workspace" "the workspace's key" "the server's AI")]
             (str " (" (:provider-label using) ", " (:model using) ")")])
          (when (and (= :personal scope) (false? allow-personal?))
            [hint "This workspace's admins require its own key: yours isn't used here."])
          (when (and (= :workspace scope) admin?)
            [policy-switch w allow-personal? load!])
          (when saved
            [:div {:style {:display :flex :gap "12px" :align-items :center :margin-bottom "12px"}}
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
