(ns local.remote
  "A local edition's connection to a Boards server (docs/DISTRIBUTION.md,
  \"Connecting a local edition\"): the standalone web app or the desktop app,
  signed in to a Personal, Team or Platform server with an API token.

  - `check-server` reads the server's /app-config and checks that its
    version works with this app (app.version).
  - `sign-in!` gets a token: the server's /auth/connect asks the person to
    sign in and to allow this app, in a popup whose answer comes back by
    postMessage (web), or in a window the desktop app's main process watches
    (`window.boardsDesktop.connectServer`).
  - `call!` is a service call to that server with the token
    (`POST <server>/api/<action>`, cross-origin, no cookies).

  The connection ({:server :token :user …}) is kept in this browser's
  storage (local.browser-db, key \"server-connection\")."
  (:require [app.api :as api]
            [app.version :as version]
            [clojure.string :as str]
            [local.browser-db :as browser-db]
            [reagent.core :as r]))

(def ^:private storage-key "server-connection")

(defonce ^{:doc "The connection: {:server :token :user {:user-id :email :name}
  :workspaces [...] :workspace-id :config}, or nil when signed out."}
  connection (r/atom nil))

(defn connected? [] (some? (:token @connection)))

;; ---------------------------------------------------------------------------
;; Addresses

(defn normalize-server
  "The origin of the server at `text` (\"boards.example.com\",
  \"http://localhost:8080/\"…): https unless a scheme is given, no path. Nil
  when it isn't an http(s) address."
  [text]
  (let [text (str/trim (str text))
        text (if (re-find #"^[a-zA-Z][a-zA-Z0-9+.-]*://" text) text (str "https://" text))]
    (try
      (let [url (js/URL. text)]
        (when (and (#{"http:" "https:"} (.-protocol url)) (seq (.-hostname url)))
          (.-origin url)))
      (catch :default _ nil))))

(defn own-origin
  "Where this app runs, as the server's /auth/connect wants it."
  []
  (if (.-boardsDesktop js/window) "boards://app" js/location.origin))

;; ---------------------------------------------------------------------------
;; Calls

(defn- fail [status message & [body]]
  (ex-info message {:status status :body (merge {:message message} body)}))

(defn fetch-json
  "fetch `url` with `init`, as a promise of the keywordized JSON body (ids as
  uuids, app.api/<-json-value); rejects with ex-info {:status :body}."
  [url init]
  (-> (js/fetch url init)
      (.catch (fn [e] (throw (fail 0 (str "Can't reach the server: " (.-message e))))))
      (.then (fn [^js res]
               (-> (.text res)
                   (.then (fn [text]
                            (let [body (when (seq text) (try (api/<-json-value (js/JSON.parse text)) (catch :default _ nil)))]
                              (if (.-ok res)
                                body
                                (throw (fail (.-status res)
                                             (or (:message body) (str "The server answered " (.-status res)))
                                             body)))))))))))

(defn call-with!
  "Service call `action` on `server` with `token`."
  [server token action params]
  (fetch-json (str server "/api/" action)
              #js {:method "POST" :credentials "omit" :mode "cors"
                   :headers #js {"content-type" "application/json" "accept" "application/json"
                                 "authorization" (str "Bearer " token)}
                   :body (js/JSON.stringify #js {:params (api/->json-value (or params {}))})}))

(defn call!
  "Service call `action` on the connected server. A 401 means the token was
  revoked: the connection is marked so (:revoked? true)."
  [action params]
  (if-let [{:keys [server token]} @connection]
    (-> (call-with! server token action params)
        (.catch (fn [e]
                  (when (= 401 (:status (ex-data e)))
                    (swap! connection assoc :revoked? true))
                  (throw e))))
    (js/Promise.reject (fail 0 "Not signed in to a server"))))

(defn check-server
  "A promise of the server's /app-config at `server` (an origin), rejecting
  with a message when it isn't a Boards server or its version doesn't work
  with this app."
  [server]
  (-> (fetch-json (str server "/app-config") #js {:credentials "omit" :mode "cors" :headers #js {:accept "application/json"}})
      (.then (fn [config]
               (when-not (and (map? config) (contains? config :auth))
                 (throw (fail 0 (str server " isn't a Boards server."))))
               (when-not (:connect config)
                 (throw (fail 0 (str server " runs a Boards server too old to sign in to from this app. Ask whoever runs it to update it."))))
               (let [result (version/compatibility config)]
                 (when-not (= :ok result)
                   (throw (fail 0 (version/incompatibility-message result config)))))
               config))
      (.catch (fn [e]
                (throw (if (ex-data e) e (fail 0 (str "Can't reach " server ": " (.-message e)))))))))

;; ---------------------------------------------------------------------------
;; Storage

(defn- save! []
  (-> (browser-db/put-value "state" storage-key
                            (when-let [c @connection]
                              (js/JSON.stringify (clj->js (-> (select-keys c [:server :token :user :workspace-id])
                                                                         (update :workspace-id #(some-> % str))
                                                                         (update-in [:user :user-id] #(some-> % str)))))))
      (.catch #(js/console.warn "Could not keep the server connection" %))))

(defn load!
  "Reads the kept connection (a promise of it, or nil)."
  []
  (-> (browser-db/get-value "state" storage-key)
      (.then (fn [text]
               (when (string? text)
                 (let [c (js->clj (js/JSON.parse text) :keywordize-keys true)]
                   (when (and (:server c) (:token c))
                     (reset! connection (-> c
                                            (update :workspace-id #(some-> % uuid))
                                            (update-in [:user :user-id] #(some-> % uuid))))
                     @connection)))))
      (.catch (fn [e] (js/console.warn "Could not read the server connection" e) nil))))

;; ---------------------------------------------------------------------------
;; Signing in

(defn- random-state []
  (let [bytes (js/Uint8Array. 16)]
    (js/crypto.getRandomValues bytes)
    (apply str (map #(.padStart (.toString % 16) 2 "0") (array-seq bytes)))))

(defn connect-url [server state]
  (str server "/auth/connect?origin=" (js/encodeURIComponent (own-origin))
       "&state=" state
       "&client=" (js/encodeURIComponent (if (.-boardsDesktop js/window) "Boards desktop" "Boards web"))))

(defn- popup-token
  "Opens the server's connect page in a popup; a promise of the token."
  [server state]
  (js/Promise.
   (fn [resolve reject]
     (let [popup (js/window.open (connect-url server state) "boards-connect" "popup,width=520,height=680")
           done (volatile! false)
           timer (volatile! nil)]
       (letfn [(finish! [f value]
                 (when-not @done
                   (vreset! done true)
                   (js/clearInterval @timer)
                   (.removeEventListener js/window "message" on-message)
                   (f value)))
               (on-message [^js e]
                 (let [^js data (.-data e)]
                   (when (and (= (.-origin e) server) data (= "boards-connect" (.-type data)) (= state (.-state data)))
                     (if-let [token (.-token data)]
                       (finish! resolve token)
                       (finish! reject (fail 0 "Signing in was cancelled."))))))]
         (if-not popup
           (reject (fail 0 "The sign-in window was blocked. Allow pop-ups for this page and try again."))
           (do (.addEventListener js/window "message" on-message)
               (vreset! timer (js/setInterval #(when (.-closed popup)
                                                 (js/setTimeout (fn [] (finish! reject (fail 0 "The sign-in window was closed."))) 500))
                                              500)))))))))

(defn- desktop-token
  "Asks the desktop app's main process to sign in (desktop/main.cjs); a
  promise of the token."
  [server state]
  (-> (.connectServer (.-boardsDesktop js/window) (connect-url server state))
      (.then (fn [^js answer]
               (cond
                 (nil? answer) (throw (fail 0 "Signing in was cancelled."))
                 (not= state (.-state answer)) (throw (fail 0 "The server's answer didn't match. Try again."))
                 (.-token answer) (.-token answer)
                 :else (throw (fail 0 "Signing in was cancelled.")))))))

(defn workspace-choices
  "The workspaces of user `user` (account.get-user) this app can sync to:
  where they may edit, and not suspended."
  [user]
  (filterv #(and (not (:suspended %)) (not (#{"viewer" "commenter"} (:role %)))) (:workspaces user)))

(defn sign-in!
  "Signs in to `server-text`: checks the server, gets a token, reads the
  account. A promise of the connection."
  [server-text]
  (if-let [server (normalize-server server-text)]
    (let [state (random-state)]
      (-> (check-server server)
          (.then (fn [config]
                   (-> (if (.-boardsDesktop js/window) (desktop-token server state) (popup-token server state))
                       (.then (fn [token]
                                (-> (call-with! server token "account.get-user" {})
                                    (.then (fn [user]
                                             (let [choices (workspace-choices user)]
                                               (reset! connection {:server server :token token :config config
                                                                   :user (select-keys user [:user-id :email :name])
                                                                   :workspaces choices
                                                                   :workspace-id (:workspace-id (first choices))})
                                               (save!)
                                               @connection)))))))))))
    (js/Promise.reject (fail 0 "Enter a server address, like boards.example.com."))))

(defn refresh!
  "Reads the account again (its workspaces, and whether the token still
  works). A promise of the connection."
  []
  (-> (call! "account.get-user" {})
      (.then (fn [user]
               (swap! connection assoc :user (select-keys user [:user-id :email :name])
                      :workspaces (workspace-choices user) :revoked? false)
               @connection))))

(defn choose-workspace! [workspace-id]
  (swap! connection assoc :workspace-id workspace-id)
  (save!))

(defn sign-out!
  "Forgets the connection, revoking its token on the server when it can be
  reached (the token is then forgotten anyway)."
  []
  (let [{:keys [server token]} @connection]
    (reset! connection nil)
    (save!)
    (if (and server token)
      (-> (fetch-json (str server "/auth/connect/revoke")
                      #js {:method "POST" :credentials "omit" :mode "cors"
                           :headers #js {"authorization" (str "Bearer " token)}})
          (.catch (fn [e] (js/console.warn "Could not revoke the server token" e))))
      (js/Promise.resolve nil))))
