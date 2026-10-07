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
