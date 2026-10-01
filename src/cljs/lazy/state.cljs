(ns lazy.state
  "Code modules loaded on demand. Original: lazy.state (main.js:205113)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::loaded-modules (fn [db _] (get-in db [::root :loaded-modules] #{})))

(defn set-loaded-modules
  "Original: Ydc. `modules` is the loader's module list (a JS array)."
  [db modules]
  (update-in db [::root :loaded-modules] (fnil into #{}) modules))

(flow/reg-event ::set-loaded-modules set-loaded-modules)
