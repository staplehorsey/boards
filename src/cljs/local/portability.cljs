(ns local.portability
  "Export and import of `.boards` files in the local library: a board, a
  folder or the whole library goes out with the uploads it references, and
  a `.boards` file comes in as copies, under My boards or a chosen folder.

  In a browser files are downloaded and chosen with a file input; in the
  desktop app the preload bridge (`window.boardsDesktop`) shows native
  dialogs. The file format lives in local.boards-file."
  (:require [app.api :as api]
            [app.state.images]
            [board.state.sync :as board-sync]
            [clojure.string :as str]
            [file.model :as file]
            [items.model :as model]
            [items.model.tree :as tree]
            [items.state :as items]
            [items.state.tree :as items.tree]
            [items.url]
            [local.boards-file :as boards-file]
            [local.browser-db :as browser-db]
            [local.library :as library]
            [reagent.core :as r]
            [red.canvas.draw]
            [red.router]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn bridge
  "The desktop app's preload API, when running there."
  ^js []
  (.-boardsDesktop js/window))

(defn notify!
  "Tells the person about a problem with an export or import."
  [message]
  (if-let [b (bridge)]
    (.showMessage b message)
    (js/alert message)))

;; ---------------------------------------------------------------------------
;; Save status

(defn- saved-label [state]
  (let [where (if (bridge) "on this computer" "in this browser")]
    (case state
      :pending (str "Saving " where "…")
      :error (str "Could not save " where)
      (str "Saved " where))))

(defonce save-status (r/atom (saved-label :ok)))

(defn- watch-save-status! []
  (.addEventListener js/window "local-save-pending" #(reset! save-status (saved-label :pending)))
  (.addEventListener js/window "local-save-ok" #(reset! save-status (saved-label :ok)))
  (.addEventListener js/window "local-save-error" #(reset! save-status (saved-label :error))))

;; ---------------------------------------------------------------------------
;; Export

(defn- descendants-of
  "Items below `item-id`, parents before children, leaving out deleted and
  trashed items and their contents."
  [db item-id]
  (loop [frontier [item-id] out []]
    (let [children (->> frontier
                        (mapcat #(vals (items/children db %)))
                        (remove #(or (items/deleted? %) (items/removed? %))))]
      (if (seq children)
        (recur (map :item-id children) (into out children))
        out))))

(defn export-items
  "The items exported for `item-id` (a board or folder, with everything in
  it), or for the whole library when nil."
  [db item-id]
  (let [item (some->> item-id (items/get-item db))]
    (cond
      (nil? item-id) (mapv model/persisted (descendants-of db library/folder-id))
      (#{:section :workspace} (:item-type item)) (descendants-of db item-id)
      item (into [item] (descendants-of db item-id))
      :else [])))

(defn- scope [item]
  (case (:item-type item)
    nil "library"
    (:section :workspace) "library"
    (:folder :multipage) "folder"
    "board"))

(defn- referenced-assets
  "Stored uploads whose id appears in the exported items' data."
  [items]
  (let [text (str/join "\n" (map boards-file/item->line items))]
    (-> (browser-db/assets)
        (.then (fn [assets]
                 (js/Promise.all
                  (to-array
                   (for [^js asset assets
                         :let [id (str (.-id asset))]
                         :when (str/includes? text (str/replace id #"\.thumbnail$" ""))]
                     (-> (.arrayBuffer (.-blob asset))
                         (.then (fn [buffer] {:id id :type (.. asset -blob -type) :bytes (js/Uint8Array. buffer)})))))))))))

(defn- download! [file-name ^js bytes]
  (let [url (js/URL.createObjectURL (js/Blob. #js [bytes] #js {:type "application/zip"}))
        a (js/document.createElement "a")]
    (set! (.-href a) url)
    (set! (.-download a) file-name)
    (.click a)
    (js/setTimeout #(js/URL.revokeObjectURL url) 1000)))

(defn- save! [file-name bytes]
  (if-let [b (bridge)]
    (.saveFile b #js {:defaultName file-name :data bytes})
    (js/Promise.resolve (download! file-name bytes))))

(defn export-file-of
  "A promise of {:name :bytes}: the `.boards` file for `item-id` (or the whole
  library when nil) of the library in `db`."
  [db item-id]
  (let [item (some->> item-id (items/get-item db))
        title (if (contains? #{nil :section :workspace} (:item-type item)) "My boards" (model/item-label item))
        exported (export-items db item-id)]
    (-> (referenced-assets exported)
        (.then (fn [assets]
                 (-> (boards-file/encode {:manifest {:scope (scope item) :title title
                                                     :source {:app (if (bridge) "boards-desktop" "boards-browser")}}
                                          :items exported
                                          :assets (vec assets)})
                     (.then (fn [bytes] {:name (boards-file/file-name title) :bytes bytes}))))))))

(defn export-file
  "A promise of {:name :bytes}: the `.boards` file for `item-id` (or the whole
  library when nil), once pending saves are written."
  [item-id]
  (export-file-of @flow/app-db item-id))

(defn- server-error
  "A promise rejected with the server's message for failed response `res`."
  [^js res fallback]
  (-> (.json res)
      (.catch (fn [_] #js {}))
      (.then (fn [^js body] (throw (js/Error. (or (.-message body) fallback)))))))

(defn- server-export!
  "Asks the server for the `.boards` file of `item-id` (or of the whole
  workspace when nil) and saves it."
  [item-id]
  (let [db @flow/app-db
        item (some->> item-id (items/get-item db))
        title (if (contains? #{nil :section :workspace} (:item-type item))
                (or (:name (flow/sub db :workspace.state.get/active-workspace)) "Workspace")
                (model/item-label item))
        params (if item-id
                 #js {"item-id" (str item-id)}
                 #js {"workspace-id" (str (flow/sub db :workspace.state.get/active-workspace-id))})]
    (-> (js/fetch "/api/workspace.export"
                  #js {:method "POST" :credentials "same-origin"
                       :headers #js {"content-type" "application/json"}
                       :body (js/JSON.stringify #js {:params params})})
        (.then (fn [^js res] (if (.-ok res) (.arrayBuffer res) (server-error res "The server refused the export"))))
        (.then #(save! (boards-file/file-name title) (js/Uint8Array. %)))
        (.catch #(notify! (str "Export failed: " (.-message %)))))))

(defn export!
  "Exports `item-id` (a board or folder), or the whole library when nil, and
  saves or downloads the file."
  ([] (export! nil))
  ([item-id]
   (cond
     (api/server-mode?) (server-export! item-id)
     (flow/sub @flow/app-db :app.state.images/uploads-in-progress)
     (notify! "Images are still uploading. Please wait before exporting.")
     :else
     (-> (library/flush!)
         (.then #(export-file item-id))
         (.then (fn [{:keys [name bytes]}] (save! name bytes)))
         (.catch #(notify! (str "Export failed: " (.-message %))))))))

;; ---------------------------------------------------------------------------
;; Import

(defn- parents-first
  "`items` ordered so every item comes after its parent (roots first)."
  [items roots]
  (let [by-parent (group-by :parent-id items)]
    (loop [frontier roots out []]
      (if (seq frontier)
        (recur (mapcat #(by-parent (:item-id %)) frontier) (into out frontier))
        out))))

(defn- prepared
  "An imported item as the local library keeps it."
  [item]
  (cond-> (assoc item :stag 0)
    (not= :object (:item-type item)) (assoc :access :readwrite :owned? true)))

(defn import-items
  "Adds remapped `items` to the library; `roots` go at the end of `parent-id`
  (My boards when nil). Mirrors how the library is loaded (app.boot) and
  how copies are added (items.state.ops.copy). Opens the first imported
  board or folder."
  [db {:keys [items roots]} parent-id]
  (let [parent (or (some->> parent-id (items/get-item db)) (items/get-item db library/folder-id))
        root-ids (set (map :item-id roots))
        ordered (map prepared (parents-first items roots))
        db (reduce (fn [db item]
                     (let [item (if (root-ids (:item-id item))
                                  (-> item
                                      (assoc :parent-id (:item-id parent))
                                      (update :data dissoc :order)
                                      (cond-> (tree/orderable-tree-item? item) (items.tree/with-default-order parent db)))
                                  item)
                           db (cond-> db (#{:file :folder :multipage} (:item-type item)) (items/init-items-parent item))]
                       (if (= :object (:item-type item))
                         (items/upsert-item db item)
                         (-> (items/upsert-item-and-sync db item)
                             (items.tree/index-item item)))))
                   db ordered)
        boards (filter #(and (= :file (:item-type %)) (= :board (file/file-type %))) ordered)
        db (reduce (fn [db board] (board-sync/sync-board! db (:item-id board))) db boards)
        opened (some->> (first (filter #(#{:file :folder :multipage} (:item-type %)) ordered)) :item-id (items/get-item db))]
    (if opened
      (flow/dispatch-next db :red.router/go (flow/sub db :items.url/labeled-route opened))
      db)))

(flow/reg-event ::import-items import-items)

(defn- local-import! [bytes parent-id]
  (-> (boards-file/decode bytes)
       (.then (fn [{:keys [items assets]}]
                (let [items (boards-file/content-items items)]
                  (when (empty? items) (throw (js/Error. "The file has no boards")))
                  (let [copies (boards-file/remap (boards-file/local-asset-urls items assets) assets)]
                    (-> (js/Promise.all
                         (to-array (for [{:keys [id type bytes]} (:assets copies)]
                                     (browser-db/put-value "assets" id (js/Blob. #js [bytes] #js {:type (or type "")})))))
                        (.then (fn []
                                 (flow/dispatch-sync ::import-items copies parent-id)
                                 (count items))))))))))

(defn- server-import!
  "Sends `bytes` to the server's import, into folder `parent-id` (the
  workspace's My boards when nil). A promise of the number of items."
  [bytes parent-id]
  (let [query (if parent-id
                (str "parent-id=" parent-id)
                (str "workspace-id=" (flow/sub @flow/app-db :workspace.state.get/active-workspace-id)))]
    (-> (js/fetch (str "/api/workspace.import?" query)
                  #js {:method "POST" :credentials "same-origin"
                       :headers #js {"content-type" "application/octet-stream"}
                       :body bytes})
        (.then (fn [^js res] (if (.-ok res) (.json res) (server-error res "The server refused the import"))))
        (.then (fn [^js body] (.-items body))))))

(defn import-bytes!
  "Imports a `.boards` file (Uint8Array) as copies under
  `parent-id` (My boards when nil). Returns a promise of the number of
  imported items."
  ([bytes] (import-bytes! bytes nil))
  ([bytes parent-id]
   (if (api/server-mode?)
     (server-import! bytes parent-id)
     (local-import! bytes parent-id))))

(defn- import-file! [^js file parent-id]
  (-> (.arrayBuffer file)
      (.then #(import-bytes! (js/Uint8Array. %) parent-id))
      (.catch #(notify! (str "Could not import " (.-name file) ": " (.-message %))))))

(defn importable-file?
  "Whether `file` is one `import!` reads: a `.boards` file."
  [^js file]
  (boolean (re-find #"(?i)\.boards$" (.-name file))))

(defn import-files!
  "Imports the importable ones of `files` (dropped on a folder) under `parent-id`."
  [files parent-id]
  (doseq [^js file (filter importable-file? files)]
    (import-file! file parent-id)))

(defonce ^:private chosen-parent (atom nil))

(defonce ^:private input
  (let [el (js/document.createElement "input")]
    (set! (.-id el) "boards-import-file")
    (set! (.-type el) "file")
    (set! (.-accept el) ".boards,application/zip")
    (set! (.-hidden el) true)
    (set! (.-onchange el) (fn [e]
                            (when-let [file (aget (.. e -target -files) 0)]
                              (-> (import-file! file @chosen-parent)
                                  (.finally #(set! (.-value el) ""))))))
    el))

(defn import!
  "Asks for a `.boards` file and imports it under `parent-id` (My boards when nil)."
  ([] (import! nil))
  ([parent-id]
   (if-let [b (bridge)]
     (-> (.openFile b)
         (.then (fn [^js chosen]
                  (when chosen
                    (-> (import-bytes! (.-data chosen) parent-id)
                        (.catch #(notify! (str "Could not import " (.-name chosen) ": " (.-message %))))))))
         (.catch #(notify! (.-message %))))
     (do (reset! chosen-parent parent-id)
         (.click input)))))

(def ^:private asset-prefix "/local/assets/")

(defonce ^:private asset-urls (atom {}))

(defn- stored-asset-url
  "A promise of a blob: URL for the upload at `url` (/local/assets/<id>), read
  from the library's storage, for the canvas to draw; nil for other URLs."
  [url]
  (when (and (string? url) (str/starts-with? url asset-prefix))
    (or (get @asset-urls url)
        (let [p (-> (browser-db/get-value "assets" (subs url (count asset-prefix)))
                    (.then (fn [blob]
                             (if blob
                               (js/URL.createObjectURL blob)
                               (do (swap! asset-urls dissoc url)
                                   (throw (js/Error. (str "No stored upload " url))))))))]
          (swap! asset-urls assoc url p)
          p))))

(defn install!
  "Adds the hidden file input used to choose a file to import, follows the
  library's save status, and lets the canvas draw stored uploads (imported
  images) straight from the library's storage, in the browser and in the
  desktop app alike."
  []
  (reset! red.canvas.draw/image-source stored-asset-url)
  (reset! save-status (saved-label :ok))
  (watch-save-status!)
  (when-not (.-isConnected input) (.append js/document.body input)))
