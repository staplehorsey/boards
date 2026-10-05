(ns app.pane.layout.debug.state
  "Whether panes show their debug overlay. Original:
  app.pane.layout.debug.state (Tce, main.js:456270-456271), which reads the
  build option [:pane :debug?] (default false). The local app sets no
  build options, so it stays off."
  (:require [uni.flow :as flow]))

(def ^:private build-options
  "The original's uni.core.config options (oXa); none are set locally."
  {})

(flow/reg-sub ::show-debug-overlay? (fn [_] (get-in build-options [:pane :debug?] false)))
