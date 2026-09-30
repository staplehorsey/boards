(ns template.state
  (:require [uni.flow :as flow]))

;; TODO(port): templates (main.js template.state); no local item is a template yet.
(flow/reg-sub ::is-template? (constantly false))
