(ns template.state.importer
  "Putting the content of a template into a file. Original: template.state.importer
  (import-template I5d, got-items F5d, import-failed G5d, import-content J5d).
  The original asks the server for the template's items and adds them when they
  arrive (got-items); here they are in the app already, so got-items follows
  at once. A file type takes the content its own way (import-content): a board
  adds the objects, in board.template.state."
  (:require [file.model :as file]
            [items.state :as items]
            [items.state.ops]
            [items.state.select :as select]
            [items.state.tip :as tip]
            [uni.flow :as flow]))

(defmulti import-content
  "Adds the items `children` of a template to `file`. Original: J5d."
  (fn [_db file _children _opts] (file/file-type file)))

(defmethod import-content :default [db _ _ _] db)

(defn- add-recent
  "Remembers `template-id` as the workspace's most recently used template
  (the last six, newest first). Original: yOc."
  [db template-id]
  (let [workspace-id (:workspace-id (items/get-item db template-id))]
    (if (items/get-item db workspace-id)
      (letfn [(update-recent [item]
                (update-in item [:data :recent-templates]
                           #(vec (take 6 (distinct (cons template-id (remove #{template-id} %)))))))]
        (flow/call-event db :items.state.ops/update-item workspace-id update-recent))
      db)))

(defn import-template
  "Starts adding template `template-id` to file `file-id`: `without-tips?`
  leaves out its tips. Does nothing while that template is being added to that
  file already. Original: I5d."
  [db {:keys [file-id template-id] :as args}]
  (let [k [file-id template-id]]
    (if (get-in db [::importing k])
      db
      (-> db
          (assoc-in [::importing k] true)
          (add-recent template-id)
          (flow/dispatch-next ::got-items args)))))

(flow/reg-event ::import-template import-template)

(defn- not-importing [db {:keys [file-id template-id]}]
  (update db ::importing dissoc [file-id template-id]))

(defn got-items
  "The template's items are there: adds them to the file, which must still be
  the one open. Original: F5d."
  [db {:keys [file-id template-id without-tips?] :as args}]
  (let [file (items/get-item db file-id)
        children (remove :deleted (vals (items/children db template-id)))
        children (if without-tips? (remove tip/tip? children) children)]
    (if (or (not= file-id (select/item-id db)) (nil? file))
      (do (js/console.warn "got-items failed: file" (str file-id) "is not the selected item" (str (select/item-id db)))
          (not-importing db args))
      (-> (import-content db file children args)
          (not-importing args)))))

(flow/reg-event ::got-items got-items)

(defn import-failed
  "Original: G5d."
  [db args]
  (not-importing db args))

(flow/reg-event ::import-failed import-failed)
