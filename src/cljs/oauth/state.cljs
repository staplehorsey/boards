(ns oauth.state
  "The OAuth consent page (/oauth, the authorization endpoint of
  server/src/oauth.rs): an app such as an MCP client asks to act for the
  user; the page says what it will be able to do and where it returns, and
  the user allows or cancels. Original: oauth.state (init-oauth-page Xvg,
  approve ewg, deny hwg; oauth.get-client-name, oauth.approve, oauth.deny)
  and the ->oauth route."
  (:require [app.api :as api]
            [app.root.state :as root]
            [uni.flow :as flow]))

(def query-keys
  "The authorization request's query parameters, passed on to the server."
  ["client_id" "redirect_uri" "response_type" "scope" "state" "code_challenge" "code_challenge_method" "resource"])

(defn- query-params []
  (let [params (js/URLSearchParams. js/location.search)]
    (into {} (keep (fn [k] (when-let [v (.get params k)] [(keyword k) v]))) query-keys)))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::loading? :loading? [::root])
(flow/reg-sub ::error :error [::root])
(flow/reg-sub ::client-name :client-name [::root])
(flow/reg-sub ::redirect-domain :redirect-domain [::root])
(flow/reg-sub ::granted-scopes :granted-scopes [::root])
(flow/reg-sub ::approving? :approving? [::root])
(flow/reg-sub ::denying? :denying? [::root])
(flow/reg-sub ::mcp? :mcp? [::root])
(flow/reg-sub ::workspace-scoped? :workspace-scoped? [::root])

(defn- message-of [e]
  (or (some-> e :body :message) "Something went wrong. Please try connecting again."))

(defn load-oauth-client-resp
  "Original: Wvg."
  [db body]
  (update db ::root merge {:loading? false
                           :client-name (:client-name body)
                           :redirect-domain (:redirect-domain body)
                           :granted-scopes (set (:granted-scopes body))
                           :mcp? (:mcp? body)
                           :workspace-scoped? (:workspace-scoped? body)}))

(flow/reg-event ::load-oauth-client-resp load-oauth-client-resp)
(flow/reg-event ::failed (fn [db message] (update db ::root merge {:loading? false :approving? false :denying? false :error message})))

(defn init-oauth-page
  "Shows the consent page and reads who is asking. Original: Xvg."
  [db]
  (let [params (query-params)]
    (if (empty? (:client_id params))
      (-> (assoc db ::root {:error "Expecting client_id query param, but none was found."})
          (root/set-root-view-id ::page))
      (do (-> (api/call! "oauth.get-client-name" params)
              (.then #(flow/dispatch ::load-oauth-client-resp %))
              (.catch #(flow/dispatch ::failed (message-of %))))
          (-> (assoc db ::root {:loading? true :params params})
              (root/set-root-view-id ::page))))))

(flow/reg-event ::init-oauth-page init-oauth-page)

(defn- answer!
  "Calls `action` with the request; goes back to the app with its answer."
  [action params]
  (-> (api/call! action params)
      (.then (fn [{:keys [redirect-url]}] (js/location.assign redirect-url)))
      (.catch #(flow/dispatch ::failed (message-of %)))))

(defn approve
  "Original: ewg."
  [db]
  (answer! "oauth.approve" (get-in db [::root :params]))
  (assoc-in db [::root :approving?] true))

(defn deny
  "Original: hwg."
  [db]
  (answer! "oauth.deny" (get-in db [::root :params]))
  (assoc-in db [::root :denying?] true))

(flow/reg-event ::approve approve)
(flow/reg-event ::deny deny)

(defn start
  "Opens the consent page when the app was opened at /oauth."
  [db]
  (cond-> db (= "/oauth" js/location.pathname) (flow/dispatch-next ::init-oauth-page)))

(flow/reg-event ::start start)
