(ns app.pane.layout.state
  "Which pane is shown in each layout slot, and which slot is active.

      {::root {:panes-by-slot {slot-id pane} :active-pane-slot-id slot-id}}

  A pane is a `Pane` record: {:pane-id :pane-N, :pane-type :item, :item-id ..,
  :opts {..}}. Its pane id is a gensym, like the original."
  (:require [app.pane.state :as pane]
            [app.root.state :as root]
            [items.state :as items]
            [items.state.errors]
            [items.state.select :as select]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(defrecord Pane [pane-id pane-type])

(defn root-state [db] (::root db))
(flow/reg-sub ::root root-state)

(defn active-pane-slot-id [layout] (or (:active-pane-slot-id layout) ::default-pane-slot))
(defn active-pane [layout]
  (or (get-in layout [:panes-by-slot (active-pane-slot-id layout)]) (:pane layout)))

(flow/reg-sub ::active-pane-slot-id active-pane-slot-id [::root])
(flow/reg-sub ::panes-by-slot :panes-by-slot [::root])
(flow/reg-sub ::pane-by-slot (fn [by-slot slot] (get by-slot slot)) [::panes-by-slot])
(flow/reg-sub ::active-pane active-pane [::root])
(flow/reg-sub ::active-pane-id :pane-id [::active-pane])
(flow/reg-sub ::active-item-id :item-id [::active-pane])
(flow/reg-sub ::active-item-id? (fn [active-id item-id] (when (some? active-id) (= active-id item-id))) [::active-item-id])
(flow/reg-sub ::active-item (fn [item] item) [:items.state/item [::active-item-id]])

(defn- update-layout [db f & args] (update db ::root #(apply f % args)))

(defn- pane-in-layout? [layout pane-id]
  (some #(= pane-id (:pane-id %)) (vals (:panes-by-slot layout))))

(defmulti on-pane-changed
  "Called when the active pane changes, dispatching on its :pane-type."
  (fn [_db pane] (:pane-type pane)))
(defmethod on-pane-changed :default [db _] db)

(defmethod on-pane-changed :item [db pane]
  (if-let [item (items/get-item db (:item-id pane))]
    (select/select-item db item (:opts pane))
    db))

(defn set-active-pane
  "Shows `pane` in the active slot. A newly shown pane is protected from state
  garbage collection until it mounts; a pane that dropped out of every slot
  is abandoned."
  [db {:keys [pane-id] :as pane}]
  (let [previous (flow/sub db ::active-pane)
        previous-id (:pane-id previous)
        new? (and pane (not= pane-id previous-id) (nil? (flow/sub db ::pane/pane pane-id)))
        db (cond-> db new? (pane/protect-pending-mount pane-id))
        db (update-layout db (fn [layout]
                               (assoc-in (dissoc layout :pane) [:panes-by-slot (active-pane-slot-id layout)] pane)))
        dropped? (and previous (not= previous-id pane-id) (not (pane-in-layout? (root-state db) previous-id)))]
    (-> (cond-> db dropped? (pane/abandon-pending-mount previous-id))
        (on-pane-changed pane)
        (hooks/apply-hooks ::pane-changed pane-id))))

(flow/reg-event ::set-active-pane set-active-pane)

(defn set-active-pane-slot-id [db slot-id]
  (let [db (update-layout db assoc :active-pane-slot-id slot-id)
        pane (flow/sub db ::active-pane)]
    (-> (on-pane-changed db pane)
        (hooks/apply-hooks ::pane-changed (:pane-id pane)))))

(flow/reg-event ::set-active-pane-slot-id set-active-pane-slot-id)

(defn open-item-in-pane
  "Opens item `item-id` in the active pane, reusing the pane if it already
  shows that item (e.g. after a load error)."
  [db item-id opts]
  (let [item (items/get-item db item-id)
        error? (or (nil? item) (some? (flow/sub db :items.state.errors/item-loading-error item-id)))
        active (flow/sub db ::active-pane)
        reopen? (and (not error?) active (= item-id (:item-id active)) (not (get-in active [:opts :error?])))]
    (if reopen?
      (-> (set-active-pane db (assoc active :opts opts))
          (hooks/apply-hooks :app.pane.state/did-reopen-item-in-pane-hook (:pane-id active) item opts))
      (let [opts (cond-> opts error? (assoc :error? true))
            pane (assoc (->Pane (keyword (gensym "pane-")) :item) :item-id item-id :opts opts)
            db (set-active-pane db pane)]
        (if error?
          (hooks/apply-hooks db :app.pane.state/did-open-error-in-pane (:pane-id pane) item-id opts)
          (hooks/apply-hooks db :app.pane.state/did-open-item-in-pane-hook (:pane-id pane) item opts))))))

;; Leaving the pane layout clears the active pane and the item selection.
(hooks/add-hook ::root/root-view-change ::root-view-change
                (fn [db previous-view-id _view-id]
                  (if (= previous-view-id ::pane-layout)
                    (let [db (set-active-pane db nil)]
                      (if-not (select/no-item-selected? db)
                        (select/clear-selection db)
                        db))
                    db)))

;; The active pane's parent. Original: the :app.pane.layout.state/pane-layout
;; go-to-parent method (main.js:439907).
(defmethod root/go-to-parent ::pane-layout [db]
  (if-let [p (flow/sub db ::active-pane)] (pane/go-to-parent db p) db))
