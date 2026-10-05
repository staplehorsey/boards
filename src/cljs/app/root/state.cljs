(ns app.root.state
  "Which top-level view the app shows (e.g. the pane layout) and its args."
  (:require [account.userevent.state]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(defn root-view-id [db] (:root-view-id db))
(flow/reg-sub ::root-view-id root-view-id)

(defn set-cursor
  "Forces a page-wide cursor (e.g. while resizing), or clears it with nil."
  [db cursor]
  (if cursor (assoc db ::cursor cursor) (dissoc db ::cursor)))

(flow/reg-sub ::cursor ::cursor)

;; ---------------------------------------------------------------------------
;; Modals: a stack (a list, the shown modal first) of {:id :args}.

(defn- modal-path "Original: Leb (app.root.state/modal-path)." [_db] [::modals])

(defn- modal-root [db] (get-in db (modal-path db)))
(flow/reg-sub ::modal-root modal-root)

(defn update-modal-root
  "Original: Oeb."
  [db f & args]
  (apply update-in db (modal-path db) f args))

(flow/reg-event ::update-modal-root update-modal-root)

(defn set-modal-root
  "Original: Neb."
  [db modals]
  (assoc-in db (modal-path db) modals))

(flow/reg-event ::set-modal-root set-modal-root)

(flow/reg-event ::merge-current-modal-args
                ;; Original: Peb.
                (fn [db args]
                  (update-modal-root db (fn [modals]
                                          (if-let [m (first modals)]
                                            (conj (rest modals) (update m :args merge args))
                                            modals)))))

(flow/reg-sub ::current-modal peek [::modal-root])
(flow/reg-sub ::current-modal? some? [::current-modal])
(flow/reg-sub ::modal-view-id :id [::current-modal])
(flow/reg-sub ::modal-view-args :args [::current-modal])

(defmulti on-close-modal
  "Runs when the shown modal `modal-id` closes. Original: Ueb."
  (fn [_db modal-id] modal-id))
(defmethod on-close-modal :default [db _] db)

(defn- close-current
  "Original: Veb."
  [db]
  (if-let [id (flow/sub db ::modal-view-id)] (on-close-modal db id) db))

(defn- track-modal
  "Original: Xeb."
  [db modal-id]
  (flow/dispatch-next db :account.userevent.state/track-page-modal modal-id))

(defn set-modal-view
  "Shows only `modal-id` (or no modal for nil). Original: $W.iG."
  ([db modal-id] (set-modal-view db modal-id nil nil))
  ([db modal-id args] (set-modal-view db modal-id args nil))
  ([db modal-id args skip-tracking?]
   (if (nil? modal-id)
     (set-modal-root (close-current db) nil)
     (cond-> (set-modal-root db (list {:id modal-id :args args}))
       (not skip-tracking?) (track-modal modal-id)))))

(flow/reg-event ::set-modal-view set-modal-view)

(defn push-modal
  "Shows `modal-id` above the open modals. Original: iC."
  ([db modal-id] (push-modal db modal-id nil))
  ([db modal-id args] (track-modal (update-modal-root db #(conj (or % ()) {:id modal-id :args args})) modal-id)))

(flow/reg-event ::push-modal push-modal)

(defn pop-modal
  "Closes the shown modal (only if it is `modal-id`). Original: jC."
  ([db] (update-modal-root (close-current db) rest))
  ([db modal-id] (if (= modal-id (flow/sub db ::modal-view-id)) (pop-modal db) db)))

(flow/reg-event ::pop-modal pop-modal)

(defn close-modal
  "Closes every modal (only if `modal-id` is shown). Original: gG."
  ([db] (set-modal-view db nil))
  ([db modal-id] (if (= modal-id (flow/sub db ::modal-view-id)) (close-modal db) db)))

(flow/reg-event ::close-modal close-modal)

(defn set-root-view-id
  "Switches the root view. Modules react through the ::root-view-change hook
  (called with the previous and new view ids)."
  [db view-id & args]
  (let [previous (flow/sub db ::root-view-id)
        db (assoc db :root-view-id view-id :root-view-args args)]
    (if (not= previous view-id)
      (hooks/apply-hooks db ::root-view-change previous view-id)
      db)))

(flow/reg-event ::set-root-view-id set-root-view-id)

(defmulti go-to-parent
  "Shows the parent of what the root view shows, by root view. Original: Jeb
  (app.root.state/go-to-parent)."
  (fn [db] (root-view-id db)))
(defmethod go-to-parent :default [db] db)

;; Original: Keb.
(flow/reg-event ::dispatch-go-to-parent (fn [db] (go-to-parent db)))
