(ns app.version
  "Which Boards this is, and which servers it works with
  (docs/DISTRIBUTION.md, \"Version handshake\").

  `version` is the release (the root package.json's, stamped by the build
  scripts through a closure define; \"dev\" in development builds).
  `protocol` numbers the wire format and API between client and server: it
  changes only when they change incompatibly, on both sides at once (the
  server's is in server/src/version.rs). Each side names the oldest protocol
  of the other it still works with.")

(goog-define version "dev")
(goog-define build "")

;; Read by scripts/version.mjs: keep the form `(def protocol N)`.
(def protocol 1)

(def min-server-protocol
  "The oldest server protocol this client works with."
  1)

(defn compatibility
  "Whether a server's /app-config (keywordized) works with this client:
  :ok, :server-too-old (the server needs updating), :client-too-old (this
  app needs updating), or :unknown (a server from before the handshake,
  which has no protocol: treated as protocol 1)."
  [{server-protocol :protocol min-client :min-client-protocol}]
  (let [server-protocol (if (number? server-protocol) server-protocol 1)
        min-client (if (number? min-client) min-client 1)]
    (cond
      (< server-protocol min-server-protocol) :server-too-old
      (< protocol min-client) :client-too-old
      :else :ok)))

(defn incompatibility-message
  "What to tell the person when `compatibility` isn't :ok, or nil."
  [result {server-version :version}]
  (case result
    :server-too-old (str "This server runs an older Boards" (when server-version (str " (" server-version ")"))
                         " than this app (" version "). Ask whoever runs it to update it.")
    :client-too-old (str "This server runs a newer Boards" (when server-version (str " (" server-version ")"))
                         " than this app (" version "). Update this app to connect.")
    nil))

(defn check-served-by-server!
  "In server mode the server serves this client, so they only disagree when
  the browser kept an old copy (its cache, the service worker): then a bar
  asks to reload. `config` is the server's /app-config."
  [config]
  (when (and config (= :client-too-old (compatibility config)))
    (let [bar (js/document.createElement "div")
          button (js/document.createElement "button")]
      (set! (.-textContent bar) (str "Boards was updated on the server (" (:version config) "). "))
      (.setAttribute bar "role" "alert")
      (.setAttribute bar "data-wc" "update-bar")
      (set! (.. bar -style -cssText)
            (str "position:fixed;left:50%;top:12px;transform:translateX(-50%);z-index:10002;padding:10px 14px;"
                 "border-radius:8px;background:#1b2129;color:#f4f6f8;font:14px system-ui,sans-serif;"
                 "box-shadow:0 6px 24px rgba(0,0,0,.3)"))
      (set! (.-textContent button) "Reload")
      (set! (.. button -style -cssText) "margin-left:8px;font:inherit;cursor:pointer")
      (set! (.-onclick button) #(js/location.reload))
      (.append bar button)
      (.append js/document.body bar))))
