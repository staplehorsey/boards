(ns app.pane.layout.debug.state
  "Whether panes show their debug overlay. Original:
  app.pane.layout.debug.state (Tce, main.js:456270-456271), which reads the
  build option [:pane :debug?] (default false). The local app sets no build
  options; a developer's local config (debug.config, \"UNICONF\", which the debug
  sidebar's Settings tab edits) can, and is read when the app starts."
  (:require [debug.config :as config]
            [uni.flow :as flow]))

(def ^:private build-options
  "The original's uni.core config options (oXa): the developer's local config."
  (config/read-config))

(flow/reg-sub ::show-debug-overlay? (fn [_] (boolean (get-in build-options [:pane :debug?] false))))
