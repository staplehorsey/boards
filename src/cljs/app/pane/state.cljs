(ns app.pane.state
  "Mounted panes and their per-pane state.

      {::root {:panes {pane-id pane}             ; panes currently mounted
               :pending-mount-pane-ids #{..}     ; opened but not yet mounted
               :pane-states {pane-id state}}}

  Pane states of panes that are neither mounted nor pending are dropped by
  ::gc-pane-states, which runs debounced after mounts change."
  (:require [items.state]
            [uni.flow :as flow]))

(defn root [db] (::root db))
(defn panes [root] (:panes root))

(flow/reg-sub ::root root)
(flow/reg-sub ::mounted-panes panes [::root])

(defn update-root [db f & args]
  (update db ::root #(apply f % args)))

(defn gc-pane-states [db]
  (let [{:keys [panes pending-mount-pane-ids]} (root db)
        keep (into (set (keys panes)) pending-mount-pane-ids)]
    (update-root db update :pane-states select-keys keep)))

(flow/reg-event ::gc-pane-states gc-pane-states)

(defn protect-pending-mount [db pane-id]
  (update-root db update :pending-mount-pane-ids (fnil conj #{}) pane-id))

(defn abandon-pending-mount [db pane-id]
  (-> (update-root db update :pending-mount-pane-ids disj pane-id)
      (flow/dispatch-debounced 100 ::gc-pane-states)))

(defn register-pane [db {:keys [pane-id] :as pane}]
  (-> (update-root db (fn [root] (-> (assoc-in root [:panes pane-id] pane)
                                     (update :pending-mount-pane-ids disj pane-id))))
      (flow/dispatch-debounced 100 ::gc-pane-states)))

(defn unregister-pane [db pane-id]
  (-> (update-root db update :panes dissoc pane-id)
      (flow/dispatch-debounced 100 ::gc-pane-states)))

(flow/reg-event ::protect-pending-mount protect-pending-mount)
(flow/reg-event ::abandon-pending-mount abandon-pending-mount)
(flow/reg-event ::register-pane register-pane)
(flow/reg-event ::unregister-pane unregister-pane)

(flow/reg-sub ::pane (fn [panes pane-id] (get panes pane-id)) [::mounted-panes])
(flow/reg-sub ::pane-item-id (fn [pane _] (:item-id pane)) (fn [pane-id] [::pane pane-id]))
(flow/reg-sub ::pane-item (fn [item _] item) (fn [pane-id] [:items.state/item [::pane-item-id pane-id]]))
(flow/reg-sub ::item-id-mounted?
              (fn [panes item-id] (boolean (when item-id (some #(= item-id (:item-id %)) (vals panes)))))
              [::mounted-panes])
(flow/reg-sub ::pane-state (fn [root pane-id] (get-in root [:pane-states pane-id])) [::root])

(defn update-pane-state [db pane-id f & args]
  (update-root db update-in [:pane-states pane-id] #(apply f % args)))

(flow/reg-event ::update-pane-state update-pane-state)

(defmulti go-to-parent
  "Shows the parent of what pane `pane` shows, by pane type. Original: eKm
  (app.pane.state/go-to-parent)."
  (fn [_db pane] (:pane-type pane)))
(defmethod go-to-parent :default [db _] db)
