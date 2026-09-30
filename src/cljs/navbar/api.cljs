(ns navbar.api
  "Navbar extension points for other modules."
  (:require [uni.flow :as flow]))

;; True when any contributing module needs the navbar hidden (e.g. presenting).
(flow/reg-multi-sub ::force-hide-navbar? (fn [inputs] (some boolean (vals inputs))))
