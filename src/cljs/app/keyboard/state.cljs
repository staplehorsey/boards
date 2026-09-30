(ns app.keyboard.state
  "Keyboard modes: which shortcut sets are active, per pane. A mode is
  entered with its options and reference counted, so nested components can
  enter the same mode. Original: vV/wV (main.js:234485-234499)."
  (:require [uni.flow :as flow]))

(defn- pane-id [opts] (get-in opts [:viewport-key :pane-id]))

(defn enter-mode
  "`modes` is {mode-key opts}."
  [db modes]
  (reduce-kv (fn [db mode opts]
               (-> db
                   (assoc-in [::root :modes (pane-id opts) mode] opts)
                   (update-in [::root :mode-refs (pane-id opts) mode] (fnil inc 0))))
             db modes))

(defn leave-mode [db modes]
  (reduce-kv (fn [db mode opts]
               (let [p (pane-id opts)
                     refs (dec (get-in db [::root :mode-refs p mode] 0))]
                 (if (pos? refs)
                   (assoc-in db [::root :mode-refs p mode] refs)
                   (-> db
                       (update-in [::root :mode-refs p] dissoc mode)
                       (update-in [::root :modes p] dissoc mode)))))
             db modes))

(flow/reg-event ::enter-mode enter-mode)
(flow/reg-event ::leave-mode leave-mode)
(flow/reg-sub ::modes (fn [db pane-id] (get-in db [::root :modes pane-id])))
;; TODO(port): the shortcuts of each mode (xV methods) and key handling.
