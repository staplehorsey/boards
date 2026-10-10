(ns notifications.state
  "The inbox: what the user is told of (a mention, a reply, a comment on a
  followed task or board, a task assigned to them). Original:
  notifications.state (list, set-read, delete and undelete, selection, the
  unread count of the navbar) and notifications.state.fetch.
  The notifications are our server's (docs/SERVER.md, Notifications); each is
  {:notification-id :notification-reason (\"mention\" \"reply\" \"comment\"
  \"assignment\") :actors [{:user-id :name}] :item-id (the board, object or
  task) :title :board-id :board-title :comment-id :thread-id :excerpt
  :created (ms) :read :removed}. They are read a page of 100 at a time, newest
  first; the server says (account event \"notifications\") when there are new
  ones. Without a server there are none, as in the reference run offline."
  (:require [app.api :as api]
            [items.state :as items]
            [notifications.model :as model]
            [app.pane.layout.state]
            [app.root.state :as root]
            [board.comment.state]
            [app.snackbar.state :as snackbar]
            [red.content-size]
            [red.router :as router]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::notifications-bar-width (fn [mini?] (if mini? "100%" 360)) [:red.content-size/mini?])
(flow/reg-sub ::active? (fn [{:keys [root-view-id]}] (contains? #{:inbox :notification} root-view-id))
              {:root-view-id [:app.root.state/root-view-id]})

(flow/reg-sub ::root ::root)
(flow/reg-sub ::notifications (fn [root] (:notifications root)) [::root])
;; Original: Ltc (unread-notifications count of the workspace).
(flow/reg-sub ::unread-count (fn [root] (or (:unread-count root) 0)) [::root])
(flow/reg-sub ::total-count (fn [root] (or (:total-count root) 0)) [::root])
(flow/reg-sub ::has-more? (fn [root] (boolean (:has-more? root))) [::root])
(flow/reg-sub ::loaded? (fn [root] (boolean (:loaded? root))) [::root])
;; Original: oSj (selected-notification-id).
(flow/reg-sub ::selected-notification-id (fn [root] (:selected-id root)) [::root])
(flow/reg-sub ::selected-notification
              (fn [{:keys [notifications selected-id]}] (some #(when (= selected-id (:notification-id %)) %) notifications))
              {:notifications [::notifications] :selected-id [::selected-notification-id]})
(flow/reg-sub ::visible-unread-count (fn [ns] (count (remove :read ns))) [::notifications])

(defn- workspace-id [db] (:active-workspace-id db))

(def fetched model/fetched)

(flow/reg-event ::fetched fetched)

(defn fetch
  "Reads the first page of notifications, or the one after `cursor`. Original:
  jye (notifications.list)."
  [db & {:keys [cursor]}]
  ;; A guest of a shared item (or an anonymous visitor) has no inbox in its workspace.
  (when (and (api/server-mode?) (workspace-id db)
             (not (:guest (some #(when (= (workspace-id db) (:workspace-id %)) %) (get-in db [:user :workspaces])))))
    (-> (api/call! "notifications.list" (cond-> {:workspace-id (workspace-id db) :limit 100}
                                          cursor (assoc :cursor cursor)))
        (.then #(flow/dispatch ::fetched % cursor))
        (.catch (fn [_] (js/console.log "Error while requesting notifications.")))))
  db)

(flow/reg-event ::fetch fetch)

(defn fetch-more
  "Reads the next page when there is one."
  [db]
  (if (and (flow/sub db ::has-more?) (get-in db [::root :cursor]))
    (fetch db :cursor (get-in db [::root :cursor]))
    db))

(flow/reg-event ::fetch-more fetch-more)

(defn- call! [db action params]
  (-> (api/call! action (assoc params :workspace-id (workspace-id db)))
      (.then #(flow/dispatch ::counts-from-server %))
      (.catch (fn [_] (flow/dispatch ::fetch)))))

(flow/reg-event ::counts-from-server (fn [db body] (model/counts db body)))

(def ^:private mark model/mark)

(defn set-read
  "Marks notifications `ids` read, or unread with `flag` false. Original: fmi
  (notifications.set-read)."
  ([db ids] (set-read db ids true))
  ([db ids flag]
   (if (seq ids)
     (do (call! db "notifications.set-read" {:notification-ids (vec ids) :flag flag})
         (mark db ids flag))
     db)))

(flow/reg-event ::set-read set-read)

(defn mark-all-read
  "Original: hmi (mark all as read)."
  [db]
  (call! db "notifications.set-read" {:all? true})
  (-> db
      (update-in [::root :notifications] (fn [ns] (mapv #(assoc % :read true) ns)))
      (assoc-in [::root :unread-count] 0)))

(flow/reg-event ::mark-all-read mark-all-read)

(defn undelete
  "Brings deleted notifications back. Original: Wli (notifications.undelete)."
  [db ids]
  (-> (api/call! "notifications.undelete" {:workspace-id (workspace-id db) :notification-ids (vec ids)})
      (.then (fn [_] (flow/dispatch ::fetch)))
      (.catch (fn [_] (flow/dispatch ::fetch))))
  db)

(flow/reg-event ::undelete undelete)

(defn delete
  "Deletes notification `id`, saying so with an Undo. Original: Sli."
  [db id]
  (let [n (some #(when (= id (:notification-id %)) %) (get-in db [::root :notifications]))]
    (call! db "notifications.delete" {:notification-ids [id]})
    (-> db
        (update-in [::root :notifications] (fn [ns] (filterv #(not= id (:notification-id %)) ns)))
        (update-in [::root :total-count] #(max 0 (dec (or % 0))))
        (cond-> (and n (not (:read n))) (update-in [::root :unread-count] #(max 0 (dec (or % 0)))))
        (cond-> (= id (get-in db [::root :selected-id])) (update ::root dissoc :selected-id))
        (snackbar/show-snackbar {:title "Deleted notification" :duration 10000
                                 :button-text "Undo"
                                 :on-click (fn [] (flow/dispatch ::undelete [id]) (flow/dispatch :app.snackbar.state/show-next-snackbar))}))))

(flow/reg-event ::delete delete)

(defn delete-all
  "Original: cmi (Delete all notifications)."
  [db]
  (call! db "notifications.delete" {:all? true})
  (update db ::root assoc :notifications [] :total-count 0 :unread-count 0 :has-more? false
         :selected-id nil))

(flow/reg-event ::delete-all delete-all)

(def ^:private open-item-event (keyword "app.boot" "open-item"))

(defn open-notification
  "Opens what notification `id` is about, marking it read: a comment's board
  with the thread open, a task's page, or the board. Original: mIi."
  [db id]
  (let [n (some #(when (= id (:notification-id %)) %) (get-in db [::root :notifications]))]
    (cond
      (or (nil? n) (:removed n))
      (assoc-in db [::root :selected-id] id)

      ;; Something shared with the user from elsewhere (an invitation, its message the
      ;; excerpt): its own address opens it, as the invitation's link does.
      (and (= "share" (:notification-reason n)) (nil? (items/get-item db (uuid (str (:item-id n))))))
      (do (js/setTimeout #(js/location.assign (str "/?item=" (:item-id n))) 0)
          (set-read db [id] true))

      :else
      (let [{:keys [board-id item-id thread-id item-type]} n
            target (if (= "task" item-type) item-id (or board-id item-id))]
        (-> db
            (set-read [id] true)
            (assoc-in [::root :selected-id] id)
            (flow/dispatch-next open-item-event target {:in-inbox? true})
            (cond-> thread-id
              (flow/dispatch-next :board.comment.state/focus-thread thread-id)))))))

(flow/reg-event ::open-notification open-notification)

;; ---------------------------------------------------------------------------
;; The inbox view

(defn show-inbox
  "Switches to the inbox: the notifications beside the open item. Original:
  notifications.routes/->inbox."
  [db & [id]]
  (let [db (flow/dispatch-next (root/set-root-view-id db :inbox) ::fetch)]
    (if id (flow/dispatch-next db ::open-notification id) db)))

(flow/reg-event ::show-inbox show-inbox)

(defn hide-inbox
  "Back to the pane layout."
  [db]
  (if (flow/sub db ::active?)
    (root/set-root-view-id db :app.pane.layout.state/pane-layout)
    db))

(flow/reg-event ::hide-inbox hide-inbox)

(defmethod router/go-route :notifications.routes/->inbox [db _] (show-inbox db))
(defmethod router/go-route :notifications.routes/->notification [db [_ {:keys [notification-id]}]]
  (show-inbox db (uuid notification-id)))

(defn start
  "Reads the notifications when the app opens on a server workspace; an inbox
  URL (/inbox or /inbox/<id>) opens the inbox."
  [db]
  (let [route (router/url->route js/location.pathname)]
    (cond-> (fetch db)
      (contains? #{:notifications.routes/->inbox :notifications.routes/->notification} (first route))
      (flow/dispatch-next :red.router/go route))))

(flow/reg-event ::start start)
