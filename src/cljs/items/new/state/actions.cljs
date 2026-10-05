(ns items.new.state.actions
  "Creating boards, docs and folders. Original: items.new.state.actions
  (w4d-B4d, J6d, K6d, b4d; main.js:235874-236042, 457801-457916)."
  (:require [app.transit]
            [file.model :as file]
            [file.state.create :as create]
            [folder.state :as folder]
            [items.state :as items]
            [items.state.ops :as ops]
            [uni.flow :as flow]))

(def ^:private folder-names
  "Names for new folders. Original: W3d."
  ["Magnificent" "Amazing" "Marvelous" "Fanciful" "Mischievous" "Fantastic" "Curious" "Quirky" "Peculiar" "Splendid"
   "Spectacular" "Impressive" "Striking" "Glorious" "Superb" "Majestic" "Awesome" "Brilliant" "Blazing" "Genius"
   "Astounding" "Astonishing" "Sensational" "Remarkable" "Stunning" "Incredible" "Wonderful" "Splendid" "Magnificent"
   "Superb" "Glorious" "Sublime" "Terrific" "Tremendous" "Phenomenal" "Sensational" "Gorgeous" "Fabulous" "Grand"
   "Fantabulous" "Amazeballs" "Smashing" "Rad" "Groovy"])

(defn new-folder-item
  "A folder in `parent`, named at random unless `data` names it.
  Original: K6d."
  ([parent] (new-folder-item parent {}))
  ([parent data]
   (let [item {:item-id (random-uuid) :parent-id (:item-id parent) :item-type :folder :created (app.transit/now)
               :data data :access :readwrite :owned? (:owned? parent)}]
     (if (nil? (get-in item [:data :name]))
       (assoc-in item [:data :name] (rand-nth folder-names))
       item))))

(defn- new-container
  "Original: J6d. A title chosen in the create-new modal
  (:items.new.state.details/title) isn't ported; new folders get a random name."
  [db {:keys [parent-id replace-visit? from]} make]
  (let [parent (flow/sub db ::items/item parent-id)]
    (folder/upsert-new-folder db (make parent {}) {:rename-in-titlebar? true :replace-visit? replace-visit? :from from})))

(defn new-folder
  "Original: A4d."
  [db opts]
  (new-container db opts new-folder-item))

(flow/reg-event ::new-folder new-folder)

(defn new-tabbed-folder-item
  "A tabbed folder in `parent`, named at random. Original: N6d."
  [parent]
  {:item-id (random-uuid) :parent-id (:item-id parent) :item-type :multipage :created (app.transit/now)
   :data {:title (rand-nth folder-names)} :access :readwrite :owned? (:owned? parent)})

(defn new-tabbed-folder
  "Creates a tabbed folder with its first page and opens it. Original: B4d."
  [db {:keys [parent-id from replace-visit?]}]
  (let [parent (flow/sub db ::items/item parent-id)
        folder (new-tabbed-folder-item parent)
        db (-> (ops/upsert-item db folder)
               (items/init-items-parent folder))]
    (create/create-file db (file/new-file folder :board {}) {:from from} {:replace-visit? replace-visit?})))

(flow/reg-event ::new-tabbed-folder new-tabbed-folder)

(defn new-file
  "Creates a file of `:file-type` in `:parent-id` and opens it. Original: w4d."
  [db {:keys [parent-id file-type from replace-visit?]}]
  (let [parent (flow/sub db ::items/item parent-id)]
    (create/create-file db (file/new-file parent file-type {}) {:from from} {:replace-visit? replace-visit?})))

(flow/reg-event ::new-file new-file)
(flow/reg-event ::new-board (fn [db opts] (new-file db (assoc opts :file-type :board))))
(flow/reg-event ::new-doc (fn [db opts] (new-file db (assoc opts :file-type :page))))
