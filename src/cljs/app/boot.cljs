(ns app.boot
  "Application startup: builds the app-db from the saved library, then opens
  the linked, last selected, or first board (creating one if there is none).
  Mirrors the local host adapter of the reference build (src/bridge.js)."
  (:require [app.pane.layout.state :as layout]
            [app.root.state :as root]
            [board.file]
            [board.state.sync :as board-sync]
            [color-mode.state :as color-mode]
            [file.model :as file]
            [file.state]
            [items.model :as model]
            [items.model.tree :as tree]
            [items.state :as items]
            [items.state.tree :as items.tree]
            [items.state.user-items :as user-items]
            [local.library :as library]
            [navbar.state :as navbar]
            [uni.flow :as flow]
            [workspace.state.section :as section]))

(defn board? [item] (and (= :file (:item-type item)) (= :board (file/file-type item))))

(defn ensure-task-container
  "Every board has a task container for its cards; create it if missing."
  [db board]
  (let [id (file/task-container-id board)]
    (if (or (nil? id) (items/get-item db id))
      db
      (let [container {:item-id id :parent-id (:item-id board) :item-type :task-container :stag 0
                       :data {:from-snapshot {:item-id (:item-id board) :stag (:stag board)}}}]
        (-> (items/upsert-item-and-sync db container)
            (items/init-items-parent container))))))

(defn open-item
  "Shows item `item-id` in the pane layout and reveals the navbar."
  [db item-id]
  (let [item (items/get-item db item-id)]
    (when-not item (throw (js/Error. "Board does not exist")))
    (-> (root/set-root-view-id db ::layout/pane-layout)
        (cond-> (board? item) (ensure-task-container item))
        (layout/open-item-in-pane item-id {})
        (navbar/show-navbar))))

(flow/reg-event ::open-item open-item)

(defn create-board
  "Creates a board at the end of My boards and opens it."
  [db title]
  (let [parent (items/get-item db library/folder-id)
        board (-> (file/new-file parent :board {:title (or title "Untitled board")})
                  (assoc :stag 0)
                  (items.tree/with-default-order parent db))]
    (-> (items/upsert-item db board)
        (items/init-items-parent board)
        (items.tree/index-item board)
        (ensure-task-container board)
        (open-item (:item-id board)))))

(flow/reg-event ::create-board create-board)

(defn- load-saved-items
  "Adds saved items: containers first (so children have somewhere to go),
  then everything else except the fixed My boards section."
  [db items]
  (let [container? #(#{:file :folder} (:item-type %))
        containers (filter container? items)
        others (remove #(or (container? %) (= library/folder-id (:item-id %))) items)]
    (as-> db db
      (reduce items/init-items-parent db containers)
      (reduce items/upsert-item db containers)
      (reduce (fn [db item]
                (if (= :object (:item-type item))
                  (items/upsert-item db item)
                  (items/upsert-item-and-sync db item)))
              db others))))

(defn- rebuild-order-indexes
  "Indexes every orderable item, giving legacy items without an order one."
  [db]
  (reduce (fn [db item]
            (if (tree/orderable-tree-item? item)
              (let [parent (items/get-item db (:parent-id item))
                    item (cond-> item (nil? (tree/order item)) (items.tree/with-default-order parent db))]
                (-> (items/upsert-item db item) (items.tree/index-item item)))
              db))
          db
          (items/all-items db)))

(defn- boards [db]
  (filter #(and (board? %) (not (items/deleted? %)) (not (items/removed? %))) (items/all-items db)))

(defn- linked-item
  "The item whose short id ends the current URL path, if any."
  [db]
  (let [path js/location.pathname]
    (some #(when (.endsWith path (model/short-id (:item-id %))) %) (items/all-items db))))

(defn boot
  "`saved` is the persisted library snapshot (a JS object) or nil."
  [db ^js saved]
  (let [data (when saved (library/read-snapshot saved))
        db (-> (library/initial-db db (:preferences data))
               (color-mode/init-root)
               (cond-> (not (:user-data data)) (section/set-section-expanded library/folder-id true))
               (load-saved-items (:items data))
               (rebuild-order-indexes))
        db (reduce (fn [db item] (user-items/upsert-user-item db item)) db (:user-data data))
        db (reduce ensure-task-container db (boards db))
        db (reduce (fn [db board] (board-sync/sync-board! db (:item-id board))) db (boards db))
        selected (or (linked-item db)
                     (when-let [id (:selected data)] (items/get-item db (uuid id))))]
    (cond
      (and selected (not (items/deleted? selected)) (not (items/removed? selected))) (open-item db (:item-id selected))
      (seq (boards db)) (open-item db (:item-id (first (boards db))))
      :else (create-board db "Untitled board"))))

(flow/reg-event ::boot boot)
