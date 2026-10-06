(ns file.state.create
  "Creating files (boards, docs). Original: file.state.create (kV, k7, lCc,
  nCc; main.js:210301-210311, 442637-442695)."
  (:require [file.model :as file]
            [items.state :as items]
            [items.state.ops :as ops]
            [items.state.rename :as rename]
            [items.state.user-items :as user-items]
            [items.url]
            [red.router]
            [uni.flow :as flow]
            [workspace.state.get]))

(defmulti did-create-file
  "What happens once a file exists, by file type. By default its title is
  renamed in the titlebar. Original: did-create-file (gMm)."
  (fn [_db item _opts] (file/file-type item)))

(defmethod did-create-file :default [db item _] (rename/begin-rename-item db item :titlebar))

;; A new doc is edited in its page, not renamed in the titlebar.
(defmethod did-create-file :page [db _item _opts] db)

(defn create-file
  "Saves the new file `item`, opens it (unless :skip-visit?), and follows it.
  Original: kV."
  ([db item user-event-data] (create-file db item user-event-data {}))
  ([db item _user-event-data {:keys [skip-visit? replace-visit?]}]
   (let [item (assoc item :workspace-id (flow/sub db :workspace.state.get/active-workspace-id))
         db (-> (ops/upsert-item db item)
                (items/init-items-parent item))
         db (if skip-visit?
              db
              (flow/dispatch-next db (if replace-visit? :red.router/replace :red.router/go)
                                  (flow/sub db :items.url/labeled-route item)))]
     ;; The original also tracks the creation (:items.state.userevent/track-create-event)
     ;; and runs the :file.state.create/on-file-created hooks (team homes).
     (-> (did-create-file db item {:skip-visit? skip-visit? :replace-visit? replace-visit?})
         (flow/dispatch-next ::user-items/assoc-in-user-item-data
                             {:parent-id (:parent-id item) :item-id (:item-id item)} [:follow] true)))))

(flow/reg-event ::create-file create-file)

(defn create-file-in
  "Creates a `file-type` file with `data` in `parent-id`. Original: k7."
  ([db parent-id file-type data user-event-data] (create-file-in db parent-id file-type data user-event-data {}))
  ([db parent-id file-type data user-event-data opts]
   (create-file db (file/new-file (flow/sub db ::items/item parent-id) file-type data) user-event-data opts)))

(flow/reg-event ::create-file-in create-file-in)
