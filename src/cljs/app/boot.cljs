(ns app.boot
  "Application startup: builds the app-db from the saved library, then opens
  the linked, last selected, or first board (creating one if there is none).
  Mirrors the local host adapter of the reference build (src/bridge.js)."
  (:require [account.state.user]
            [app.api :as api]
            [app.pane.layout.state :as layout]
            [board.embed.state :as embed]
            [board.viewport.state :as viewport]
            [items.url]
            [board.comment.state]
            [notifications.state]
            [app.root.state :as root]
            [board.file]
            [board.state.sync :as board-sync]
            [color-mode.state :as color-mode]
            [file.model :as file]
            [file.state]
            [items.model :as model]
            [items.model.tree :as tree]
            [items.state :as items]
            [items.state.errors :as items.errors]
            [items.state.tree :as items.tree]
            [items.state.user-items :as user-items]
            [local.library :as library]
            [navbar.state :as navbar]
            [task.state.fields]
            [uni.flow :as flow]
            [workspace.state.get]
            [workspace.state.section :as section]))

(defn board? [item] (and (= :file (:item-type item)) (= :board (file/file-type item))))

(defn ensure-task-container
  "Every board has a task container for its cards; create it if missing. With
  a server it carries the default task fields config (Status, Lead, Member),
  as the server gives the containers it makes; offline it has none, and the
  fields don't show, as in the original run offline. Not where the user may
  only read the board (a viewer, or a members' setting): the server would
  refuse it."
  [db board]
  (let [id (file/task-container-id board)]
    (if (or (nil? id) (items/get-item db id) (and (:access board) (not= :readwrite (:access board))))
      db
      (let [container {:item-id id :parent-id (:item-id board) :item-type :task-container :stag 0
                       :data (cond-> {:from-snapshot {:item-id (:item-id board) :stag (:stag board)}}
                               (api/server-mode?) (assoc :config task.state.fields/default-config))}]
        (-> (items/upsert-item-and-sync db container)
            (items/init-items-parent container))))))

(declare open-item)

(defn- thread-root
  "The first comment of the thread `comment` is in."
  [db comment]
  (let [parent (items/get-item db (get-in comment [:data :attached-to-id]))]
    (if (= :comment (:item-type parent)) parent comment)))

(defn- open-comment
  "A comment link (/<board>-comment-<id>) or a notification names a comment:
  its board opens with its thread focused (a task's comments are on the
  task's page). Original: the route of a comment (common.comment.state/url)
  with focus-selected-item."
  [db comment]
  (let [root (thread-root db comment)
        object (items/get-item db (get-in root [:data :attached-to-id]))]
    (if (= :task (:item-type object))
      (open-item db (:item-id object))
      (-> (open-item db (:parent-id comment))
          (flow/dispatch-next :board.comment.state/focus-thread (:item-id root))))))

(defn open-item
  "Shows item `item-id` in the pane layout and reveals the navbar. A comment
  opens its board on the thread. The inbox stays only for a notification's item
  (`:in-inbox?`, notifications.state/open-notification); opening anything else
  (the navbar, a link, a new item) leaves it, as the original's route to the
  item does."
  [db item-id & [{:keys [in-inbox?]}]]
  (let [item (items/get-item db item-id)]
    (when-not item (throw (js/Error. "Board does not exist")))
    (if (= :comment (:item-type item))
      (open-comment db item)
      (-> (root/set-root-view-id db (if (and in-inbox? (flow/sub db :notifications.state/active?)) :inbox ::layout/pane-layout))
          (cond-> (board? item) (ensure-task-container item))
          (layout/open-item-in-pane item-id {})
          (navbar/show-navbar)))))

(flow/reg-event ::open-item open-item)

(defn- private-section-id
  "The active workspace's My boards section (the local library's fixed one)."
  [db]
  (or (:private-section-id (flow/sub db :workspace.state.get/active-workspace)) library/folder-id))

(defn create-board
  "Creates a board at the end of My boards and opens it. With a server, the
  workspace's first board goes in its shared section (every member sees it);
  boards made later go where they are made (the private section by default)."
  [db title]
  (let [parent (items/get-item db (or (:shared-section-id (flow/sub db :workspace.state.get/active-workspace))
                                      (private-section-id db)))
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
  (let [container? #(#{:file :folder :multipage} (:item-type %))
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
  "Indexes every orderable item, giving an item without an order one."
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
  "The item whose short id the current URL path names (before the @ of its
  options), if any."
  [db]
  (let [short-id (items.url/short-id-from-slug (last (clojure.string/split js/location.pathname #"/")))]
    (some #(when (= short-id (model/short-id (:item-id %))) %) (items/all-items db))))

(defn- open-initial
  "Readies the boards, then opens the linked, `selected-id`, or first board
  (creating one if there is none)."
  [db selected-id]
  (let [db (reduce ensure-task-container db (boards db))
        db (reduce (fn [db board] (board-sync/sync-board! db (:item-id board))) db (boards db))
        selected (or (linked-item db)
                     (when selected-id (items/get-item db selected-id)))]
    (cond
      (and selected (not (items/deleted? selected)) (not (items/removed? selected)))
      ;; A link to a board position opens the board at that view.
      (cond-> db
        (linked-item db) (viewport/set-linked-view (:item-id selected)
                                                   (items.url/view-from-slug (last (clojure.string/split js/location.pathname #"/"))))
        (and (linked-item db) (items.url/presentation-from-slug (last (clojure.string/split js/location.pathname #"/"))))
        (flow/dispatch-delayed 800 (keyword "board.present.primary.state" "start-presenting") :no-fullscreen? true)
        true (open-item (:item-id selected)))
      (seq (boards db)) (open-item db (:item-id (first (boards db))))
      :else (create-board db "Untitled board"))))

(defn boot
  "`saved` is the persisted library snapshot (a JS object) or nil."
  [db ^js saved]
  (let [data (when saved (library/read-snapshot saved))
        db (-> (library/initial-db db (:preferences data))
               (color-mode/init-root)
               (cond-> (not (:user-data data)) (section/set-section-expanded library/folder-id true))
               (load-saved-items (:items data))
               (rebuild-order-indexes))
        db (reduce (fn [db item] (user-items/upsert-user-item db item)) db (:user-data data))]
    (open-initial db (some-> (:selected data) uuid))))

(flow/reg-event ::boot boot)

;; ---------------------------------------------------------------------------
;; Server mode

(defn- load-server-items
  "Adds a workspace's items from the server: the workspace item, then the
  containers (so children have somewhere to go), then everything else.
  Objects that came without :gfx are rendered."
  [db items]
  (let [container? #(#{:section :trash :folder :file :multipage} (:item-type %))
        workspace? #(= :workspace (:item-type %))
        containers (filter container? items)
        db (as-> db db
             (reduce items/upsert-item db (filter workspace? items))
             (reduce items/init-items-parent db containers)
             (reduce items/upsert-item db containers)
             (reduce items/upsert-item db (remove #(or (container? %) (workspace? %)) items)))]
    (reduce (fn [db board] (board-sync/render-unrendered db (:item-id board)))
            db (filter board? containers))))

(defn- with-section-policy
  "The server's My boards section with the policy the client expects."
  [db workspace-id user-id]
  (reduce (fn [db section]
            (if (get-in section [:data :policy])
              db
              (items/upsert-item db (assoc-in section [:data :policy] {:workspace-id workspace-id :owner {:user-id user-id}}))))
          db (filter #(= :section (:item-type %)) (items/all-items db))))

(defn boot-server
  "Boots from a server workspace: `user` as the client keeps it (with its
  :workspaces), the active `workspace-id`, its `items` from items.sync and
  the user's saved `preferences` (nil the first time)."
  [db {:keys [user workspace-id items preferences selected-id item-error]}]
  (let [section-id (:private-section-id (some #(when (= workspace-id (:workspace-id %)) %) (:workspaces user)))
        db (-> db
               (assoc :logged-in? true
                      :user (assoc user :data (or preferences {}))
                      :active-workspace-id workspace-id)
               (color-mode/init-root)
               (cond-> (and section-id (nil? preferences)) (section/set-section-expanded section-id true))
               (load-server-items items)
               (with-section-policy workspace-id (:user-id user))
               (rebuild-order-indexes)
               ;; The daily digest goes out in the person's morning. Original: BKb.
               (flow/dispatch-next :account.state.user/save-timezone)
               ;; Opened by an Embed… code: the app shows the board alone (board.embed.state).
               (embed/init selected-id))]
    (if item-error
      ;; An item the user was sent to can't be opened (no access, or it needs a link's
      ;; password): its pane shows why. Original: the item loading error pages (jBi).
      (-> (items.errors/set-item-error db (:item-id item-error) (:error item-error) (:details item-error))
          (root/set-root-view-id ::layout/pane-layout)
          (layout/open-item-in-pane (:item-id item-error) {})
          (navbar/show-navbar))
      (open-initial db selected-id))))

(flow/reg-event ::boot-server boot-server)
