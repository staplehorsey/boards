(ns search.state.combined-menu
  "The global search popup and its search over the local library. Original:
  search.state.combined-menu (open-global-search, set-search-text).

  The original asks the server's index; locally it fails (\"Search failed.
  Please try again.\"). Here the boards, folders and the text of objects are
  searched in the library itself.

      {::root {:open? bool :text string :scope-id item-id}}

  :scope-id narrows the search to the objects of one file (the command
  \"Search in this board…\", Original: file-find, aPd), or to what a folder
  holds, at any depth (\"Search in Private…\", \"Search in Team…\", \"Search
  in this folder…\", Original: gqi with aPd); without it the workspace is
  searched."
  (:require [board.selection.state]
            [board.text.layout :as layout]
            [board.viewport.state]
            [clojure.string :as str]
            [items.model :as model]
            [items.state :as items]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::open? :open? [::root])
(flow/reg-sub ::search-text #(or (:text %) "") [::root])

(flow/reg-sub ::scope-id :scope-id [::root])

(defn open-global-search [db] (assoc-in db [::root :open?] true))

(defn open-file-search
  "Opens the search over the objects of file `file-id`. Original: aPd."
  [db file-id]
  (update db ::root assoc :open? true :scope-id file-id :text ""))

(defn open-folder-search
  "Opens the search over what folder (or section) `folder-id` holds. Original: gqi, aPd."
  [db folder-id]
  (update db ::root assoc :open? true :scope-id folder-id :text ""))

(flow/reg-event ::open-folder-search open-folder-search)

(defn scope-label
  "How a search's scope is named: Private (the person's own section), Team
  (a team's section), or this folder, board, doc… Original: gqi."
  [db item]
  (cond
    (= (:item-id item) (:private-section-id (flow/sub db :workspace.state.get/active-workspace))) "Private"
    (and (= :section (:item-type item)) (some? (get-in item [:data :team-id]))) "Team"
    :else (str "this " (model/item-type-name item))))

(flow/reg-sub ::scope-label (fn [db item] (when item (scope-label db item))))

(defn- within
  "The ids of everything under `root-id`, at any depth."
  [db root-id]
  (let [by-parent (group-by :parent-id (items/all-items db))]
    (loop [todo [root-id] seen #{}]
      (if-let [id (peek todo)]
        (let [kids (remove seen (map :item-id (get by-parent id)))]
          (recur (into (pop todo) kids) (into seen kids)))
        seen))))

(defn close [db] (assoc-in db [::root :open?] false))
(defn reset [db] (dissoc db ::root))
(defn set-search-text [db text] (assoc-in db [::root :text] text))

(flow/reg-event ::open-global-search open-global-search)
(flow/reg-event ::open-file-search open-file-search)
(flow/reg-event ::close close)
(flow/reg-event ::reset reset)
(flow/reg-event ::set-search-text set-search-text)

(defn- listed? [item] (and (not (items/deleted? item)) (not (items/removed? item))))

(defn object-text
  "The words typed into an object."
  [object]
  (->> (vals (get-in object [:data :content]))
       (map layout/block-text)
       (str/join " ")))

(defn- includes? [s q] (and (string? s) (str/includes? (str/lower-case s) q)))

(defn search
  "Boards, folders and objects matching `text`: {:items [item] :objects
  [{:object :board :text}]}, by the words they contain. In a file's scope
  (`scope-id`) only that file's objects are searched."
  [db text scope-id]
  (let [q (str/lower-case (str/trim (or text "")))]
    (if (str/blank? q)
      {:items [] :objects []}
      (let [scope (when scope-id (items/get-item db scope-id))
            file-scope? (= :file (:item-type scope))
            all (filter listed? (items/all-items db))
            all (cond
                  file-scope? (filter #(= scope-id (:parent-id %)) all)
                  scope (let [ids (within db scope-id)] (filter #(contains? ids (:item-id %)) all))
                  :else all)]
        {:items (if file-scope?
                  []
                  (vec (take 20 (filter #(and (#{:file :folder} (:item-type %)) (includes? (model/item-label %) q)) all))))
         :objects (vec (take 20 (for [o all
                                      :when (= :object (:item-type o))
                                      :let [t (object-text o)
                                            board (items/get-item db (:parent-id o))]
                                      :when (and board (listed? board) (includes? t q))]
                                  {:object o :board board :text t})))}))))

(flow/reg-sub ::results
              (fn [db text] (search db text (get-in db [::root :scope-id]))))

(flow/reg-event ::go-to-object
                ;; Selects `object` of the open board and brings it into view: the click on a result
                ;; of a file's search.
                (fn [db object]
                  (let [vk (flow/sub db :board.viewport.state/backup-file-viewport-key)]
                    (if (and vk (= (:file-id vk) (:parent-id object)))
                      (-> db
                          (close)
                          (reset)
                          (as-> db (flow/dispatch-next db :board.selection.state/select-object vk object))
                          (as-> db (flow/dispatch-next db :board.viewport.state/zoom-to-object-ids vk [(:item-id object)])))
                      db))))
