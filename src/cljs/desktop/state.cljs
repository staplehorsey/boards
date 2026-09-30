(ns desktop.state
  "State of the desktop (Electron) shell."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::suppress-animation? :suppress-animation? [::root])
