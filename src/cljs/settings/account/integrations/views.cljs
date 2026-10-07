(ns settings.account.integrations.views
  "The apps connected to the account by signing in with OAuth (an MCP client
  such as Claude.ai's connectors), each with Remove integration. Original:
  settings.account.integrations (installations.get, installations.remove;
  load-installations h_i, remove-installation l_i; \"Remove integration\",
  \"Integration removed successfully\")."
  (:require [app.api :as api]
            [common.button :refer [styled-button]]
            [reagent.core :as r]))

(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def ^:private border "var(--us-border-base-1a2a8605)")

(defn- load! [state]
  (-> (api/call! "installations.get" {})
      (.then #(swap! state assoc :installations (:installations %) :loaded? true))
      (.catch (fn [_] (swap! state assoc :loaded? true)))))

(defn- remove! [state id]
  (-> (api/call! "installations.remove" {:installation-id id})
      (.then (fn [_] (swap! state assoc :notice "Integration removed successfully") (load! state)))
      (.catch (fn [_] (swap! state assoc :notice "Integration not found - maybe it was already removed") (load! state)))))

(defn connected-apps []
  (r/with-let [state (r/atom {})
               _ (load! state)]
    (let [{:keys [installations loaded? notice]} @state]
      [:div {:data-wc :connected-apps :style {:margin-top "20px"}}
       [:h3 {:style {:margin "0 0 4px" :font-size "16px" :font-weight 600}} "Connected apps"]
       [:p {:style {:margin "4px 0 12px" :color fg-subtle :font-size "13px"}}
        "Apps you signed in to with your Boards account, such as Claude's connectors: give them the MCP URL above "
        "and they ask you to allow access. They act as you in all your workspaces."]
       (when notice [:p {:role :status :style {:font-size "13px"}} notice])
       (cond
         (not loaded?) nil
         (empty? installations) [:p {:style {:color fg-subtle :font-size "13px"}} "No apps are connected."]
         :else
         (for [{:keys [installation-id client-name created last-used]} installations]
           ^{:key (str installation-id)}
           [:div {:style {:display :flex :align-items :center :gap "8px" :padding "8px 0" :border-bottom (str "1px solid " border)}}
            [:div {:style {:flex 1 :font-weight 500}} client-name]
            [:span {:style {:color fg-subtle :font-size "12px"}}
             (if last-used (str "Last used " (subs (str last-used) 0 10)) (str "Connected " (subs (str created) 0 10)))]
            [styled-button {:variant :secondary :size :s :aria-label (str "Remove " client-name)
                            :on-click #(remove! state installation-id)}
             "Remove integration"]]))])))
