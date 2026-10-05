(ns folder.state
  "Creating and opening folders. Original: select-item :folder (main.js:463259); Trash
  uses the same method (439357)."
  (:require [items.state :as items]
            [items.state.imp]
            [items.state.ops :as ops]
            [items.state.rename :as rename]
            [items.url]
            [items.state.select :as select]
            [red.router]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn- select-folder [db item opts]
  (if (= (flow/sub db :workspace.state.get/active-workspace-id)
         (flow/sub db :items.state/item-workspace-id (:item-id item)))
    (do (when (get-in item [:data :import-id])
          (flow/dispatch :items.state.imp/backend-import item))
        (select/select db item opts))
    db))

(defmethod select/select-item :folder [db item opts] (select-folder db item opts))
(defmethod select/select-item :trash [db item opts] (select-folder db item opts))

(defn upsert-new-folder
  "Saves the new folder, renames it in the titlebar if asked, and opens it.
  Original: :folder.state/upsert-new-folder (b4d)."
  [db folder {:keys [rename-in-titlebar? replace-visit?]}]
  (let [db (-> (ops/upsert-item db folder)
               (items/init-items-parent folder))
        db (if rename-in-titlebar? (rename/begin-rename-item db folder :titlebar) db)]
    ;; The original also tracks the creation (:items.state.userevent/track-create-event).
    (flow/dispatch-next db (if replace-visit? :red.router/replace :red.router/go)
                        (flow/sub db :items.url/labeled-route folder))))

(flow/reg-event ::upsert-new-folder upsert-new-folder)

