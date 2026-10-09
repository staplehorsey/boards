(ns app.api
  "Account session state and the service boundary.

  Two modes, chosen at boot (app.main):

  - **Local** (no server): the library is always logged in, and service calls
    are answered locally, as the reference's host adapter answers them
    (src/bridge.js, over the original $W.Lv).
  - **Server** (`GET /app-config` answered, see docs/SERVER.md): calls are
    `POST /api/<action>` with `{\"params\": …}` and the session cookie; a 401
    goes to the login page."
  (:require [clojure.string :as str]
            [app.version.state]
            [local.browser-db :as browser-db]
            [uni.flow :as flow]))

(defn logged-in? [db] (:logged-in? db))
(flow/reg-sub ::logged-in? logged-in?)
(flow/reg-sub ::shift-token :shift-token)

;; The original reads the session cookie (zfb); the local app has one user,
;; and in server mode the boot only gets here once logged in.
(flow/reg-event ::init (fn [db] (assoc db :logged-in? true)))

;; ---------------------------------------------------------------------------
;; Mode

(defonce ^{:doc "The server's /app-config ({:login-url :billing :workspace-id}),
  or nil in local mode."}
  server-config (atom nil))

(defn server-mode? [] (some? @server-config))
(flow/reg-sub ::server-mode? (fn [_] (server-mode?)))
(flow/reg-sub ::billing? (fn [_] (boolean (:billing @server-config))))

(defn platform?
  "Whether the server has the platform's parts (/app-config `mode`, server config::Mode): billing,
  usage, bug and abuse reports, the platform admin, custom domains. A self-hosted server (`selfhost`)
  has none of them; a server that doesn't say is taken to have them."
  []
  (not= "selfhost" (:mode @server-config)))
(flow/reg-sub ::platform? (fn [_] (platform?)))

(defn email?
  "Whether the server sends email (/app-config `email`: SMTP_URL, or the
  development capture). A server without it offers no notification email,
  digest or reset by email. The local app keeps the original's settings
  page as it is."
  []
  (or (not (server-mode?)) (boolean (:email @server-config))))

(flow/reg-sub ::email? (fn [_] (email?)))

(defn- parity-run? []
  (.has (js/URLSearchParams. js/location.search) "parity"))

(defn detect-server!
  "Resolves with the server's app config (and switches to server mode) when
  the page is served by the Boards server; with nil otherwise. Parity runs
  are always local."
  []
  (if (or (parity-run?) (not (exists? js/fetch)))
    (js/Promise.resolve nil)
    (-> (js/fetch "/app-config" #js {:credentials "same-origin" :headers #js {:accept "application/json"}})
        (.then (fn [^js res]
                 (if (and (.-ok res) (some-> (.. res -headers (get "content-type")) (str/includes? "json")))
                   (.json res)
                   nil)))
        (.then (fn [cfg]
                 (when cfg
                   (reset! server-config (js->clj cfg :keywordize-keys true)))))
        (.catch (constantly nil)))))

(defn login-url
  "Where to log in, coming back to the current page afterwards."
  []
  (let [base (or (:login-url @server-config) "/auth/login")
        next (str js/location.pathname js/location.search)]
    (str base (if (str/includes? base "?") "&" "?") "next=" (js/encodeURIComponent next))))

(defn go-to-login! [] (js/location.assign (login-url)))

(defn go-to-2fa-setup!
  "A workspace requires two-factor sign-in and this account hasn't set it
  up: the server's sign-in page sets it up, then comes back."
  []
  (js/location.assign (str "/auth/login?setup-2fa=1&next="
                           (js/encodeURIComponent (str js/location.pathname js/location.search)))))

(defn logout!
  "Ends the session: a form POST to /auth/logout, which goes on to the
  identity provider's logout (a redirect a fetch couldn't follow)."
  []
  (let [form (js/document.createElement "form")]
    (set! (.-method form) "POST")
    (set! (.-action form) "/auth/logout")
    (set! (.. form -style -display) "none")
    (.appendChild js/document.body form)
    (.submit form)))

;; ---------------------------------------------------------------------------
;; JSON

(def ^:private uuid-re #"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

(defn- id-key? [k]
  (let [n (name k)] (or (str/ends-with? n "-id") (str/ends-with? n "-ids"))))

(defn ->json-value
  "Params as JSON-able JS: keywords by name, uuids as strings."
  [x]
  (cond
    (uuid? x) (str x)
    (keyword? x) (name x)
    (map? x) (let [o #js {}]
               (doseq [[k v] x] (aset o (if (keyword? k) (name k) (str k)) (->json-value v)))
               o)
    (coll? x) (into-array (map ->json-value x))
    :else x))

(defn <-json-value
  "A JSON answer as clj, keywordized; id strings (keys ending in -id or -ids)
  become uuids, as the client keeps them."
  ([x] (<-json-value x false))
  ([x id?]
   (cond
     (array? x) (mapv #(<-json-value % id?) x)
     (and (some? x) (= js/Object (.-constructor x)))
     (into {} (map (fn [k] (let [kw (keyword k)] [kw (<-json-value (aget x k) (id-key? kw))])))
           (js-keys x))
     (and id? (string? x) (re-matches uuid-re x)) (uuid x)
     :else x)))

;; ---------------------------------------------------------------------------
;; Calls

(defn fetch-action
  "POSTs action with params; resolves with {:status :body}, rejects with it
  (or with {:status 0} when the network failed). A 401 goes to the login,
  unless :no-login? (the boot asks for a visitor session first)."
  [action params & [{:keys [no-login?]}]]
  (-> (js/fetch (str "/api/" action)
                #js {:method "POST" :credentials "same-origin"
                     :headers #js {"content-type" "application/json" "accept" "application/json"}
                     :body (js/JSON.stringify #js {:params (->json-value (or params {}))})})
      (.then (fn [^js res]
               ;; A server upgraded under the open app: offer to reload (app.version.state).
               (let [served (.get (.-headers res) "x-boards-version")
                     booted (:version @server-config)]
                 (when (and served booted (not= served booted))
                   (flow/dispatch :app.version.state/set-new-version-available served)))
               (-> (.text res)
                   (.then (fn [text]
                            (let [body (when (seq text)
                                         (try (<-json-value (js/JSON.parse text)) (catch :default _ {:message text})))
                                  reply {:status (.-status res) :body body}]
                              ;; A sensitive change asks to confirm who it is (account.state.reauth), not to log in.
                              (when (and (= 401 (.-status res)) (not no-login?) (not= "fresh-token-required" (:error body))) (go-to-login!))
                              (when (and (= 403 (.-status res)) (= "totp-setup-required" (:error body)))
                                (go-to-2fa-setup!))
                              (if (.-ok res) reply (throw (ex-info "request failed" reply)))))))))
      (.catch (fn [e]
                (throw (if-let [data (ex-data e)] data {:status 0 :body {:message (str e)}}))))))

(defn call!
  "fetch-action as a promise of the body, rejecting with {:status :body}."
  [action params]
  (-> (fetch-action action params) (.then #(:body %))))

(def unavailable-message "This feature still depends on an unavailable online service.")

(defn- local-asset-url [id] (str "/local/assets/" id))

(defn- local-response
  "The body the local host returns for `action`, or ::unsupported."
  [db action params]
  (case action
    ;; Uploads go to the browser's own store (the service worker, /local/assets).
    "bucket.presign" (let [id (random-uuid)]
                       {:url (local-asset-url id) :upload-url (local-asset-url id) :s3-key (str id)})
    ;; The image of a copy's objects goes to the browser's own store under the name it asked for.
    "imager.presign-object-request" {:url (local-asset-url (:request-key params)) :upload-url (local-asset-url (:request-key params))}
    "attachment.initiate-upload" (let [id (:attachment-id params)]
                                   {:parts (vec (for [i (range 1 (inc (:num-of-parts params)))]
                                                  {:part-number i :url (str (local-asset-url id) ".part-" i)}))})
    "attachment.presign-thumbnail-upload-url" {:upload-url (str (local-asset-url (:attachment-id params)) ".thumbnail")}
    "attachment.presign-thumbnail-download-urls" {:urls (into {} (map (fn [id] [id (local-asset-url id)])) (:attachment-ids params))}
    "attachment.download" {:url (local-asset-url (:attachment-id params))}
    "account.get-user" (:user db)
    "account.get-avatar" {:name "Local user" :first-name "Local user" :initials "L"}
    "workspace.list-members" [(:user db)]
    "workspace.get-member-stats" {:editors 1 :members 1}
    ("team.get-workspace-teams" "integrations.get-all" "items.list-recents") []
    ("items.remove-recent" "items.update-recent" "account.accept-terms" "account.update-user-data") {}
    ::unsupported))

(def ^:private local-only-actions
  "Actions the server doesn't have: answered locally in server mode too."
  #{"integrations.get-all" "items.list-recents" "items.remove-recent" "items.update-recent"
    "account.accept-terms"})

(defn- local-request [db action params on-success on-failure]
  (let [body (local-response db action params)]
    (if (= ::unsupported body)
      (do (js/console.warn unavailable-message action)
          (when on-failure (js/setTimeout #(on-failure {:status 501 :body {:message unavailable-message}}))))
      (when on-success (js/setTimeout #(on-success {:status 200 :body body}))))))

(defn service!
  "A promise of the body of service call `action`, answered by the server in
  server mode and by the local host otherwise (rejects with {:status :body}).
  Original: the host's service boundary ($W.Lv) called by the upload code."
  [action params]
  (cond
    (and (server-mode?) (not (local-only-actions action)))
    (call! action params)

    ;; The local store merges an upload's parts when told it is complete.
    (= "attachment.complete-upload" action)
    (-> (browser-db/complete-upload (str (:attachment-id params)))
        (.then (constantly {}))
        (.catch (fn [e] (throw (ex-info "request failed" {:status 500 :body {:message (str "Local upload completion failed: " (.-message e))}})))))

    :else
    (js/Promise. (fn [resolve reject]
                   (local-request @flow/app-db action params #(resolve (:body %)) reject)))))

(defonce ^{:doc "Called with [request on-success on-failure] when the server answers a
  request with 401 fresh-token-required: account.state.reauth asks the user to
  confirm who they are, then sends the request again. Original: the
  require-reauth branch of $W.Lv's reply handling."}
  reauth-handler (atom nil))

(defn fresh-token-required? [reply]
  (and (= 401 (:status reply)) (= "fresh-token-required" (some-> reply :body :error))))

(defn request
  "Performs service call {:action :params}: calls (on-success {:status :body})
  or (on-failure {:status :body}) on a later tick, like the host's replies.
  Returns db unchanged."
  [db {:keys [action params] :as req} on-success on-failure]
  (if (and (server-mode?) (not (local-only-actions action)))
    (.then (fetch-action action params)
           (fn [reply] (when on-success (on-success reply)))
           (fn [reply]
             (if-let [reauth (and (fresh-token-required? reply) @reauth-handler)]
               (reauth req on-success on-failure)
               (do (js/console.warn "Service call failed" action (clj->js reply))
                   (when on-failure (on-failure reply))))))
    (local-request db action params on-success on-failure))
  db)
