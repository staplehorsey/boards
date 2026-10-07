(ns template.browser.state
  "The template browser: a dialog to find a template and use it, for a new file or
  for one that is open. Original: template.browser.state (init z6d, set-query r6d,
  results S6d, preview-template q6d, use-template e7d, close G6d,
  close-and-go-to-library H6d).
  Its state is the query (what the left side asked for: suggestions, the user's
  own templates, all of them, a search, a category), the template shown in the
  preview if any and where it was opened from (:source, for tracking) and for
  (:file-id, the file the template goes into; none for a new file)."
  (:require [account.userevent.state :as userevent]
            [app.root.state :as root]
            [clojure.string :as str]
            [file.model :as file]
            [items.state :as items]
            [items.url]
            [red.router]
            [template.browser.model :as model]
            [template.builtin :as builtin]
            [template.state :as template]
            [template.state.importer :as importer]
            [uni.flow :as flow]
            [workspace.state.get]))

(def modal-id
  "The browser's id as a modal. Original: J7d."
  :template.browser.state/browser)

(flow/reg-sub ::root ::root)
(flow/reg-sub ::query (fn [root] (or (:query root) {:type :suggested})) [::root])
(flow/reg-sub ::source :source [::root])
(flow/reg-sub ::target-file-id :file-id [::root])
(flow/reg-sub ::template-id-to-preview :template-id-to-preview [::root])

(flow/reg-sub ::importing?
              ;; Whether the template goes into a file that is open (and not a new one).
              (fn [file-id] (some? file-id)) [::target-file-id])

(flow/reg-sub ::selected-file-type-name
              ;; What the target file is: \"board\", for the headings. Original: u6d.
              (fn [db]
                (when-let [id (get-in db [::root :file-id])]
                  (some-> (items/get-item db id) file/file-type name str/lower-case))))

(flow/reg-sub ::searching? model/searching? [::query])

(flow/reg-sub ::workspace-name :name [:workspace.state.get/active-workspace])

(flow/reg-sub ::results
              ;; The templates for a query (by default the current one). Original: S6d.
              (fn [{:keys [current available recent-ids builtin]} query]
                (model/results (or query current) available recent-ids shuffle builtin))
              (fn [& _] {:current [::query] :available [::template/templates] :recent-ids [::template/recent-template-ids]
                         :builtin [::builtin/items]}))

(flow/reg-sub ::no-results? (fn [results] (empty? results)) [::results])

(flow/reg-sub ::template-to-preview
              (fn [db] (when-let [id (get-in db [::root :template-id-to-preview])]
                         (or (items/get-item db id) (builtin/item-by-id id)))))

(defn init
  "The browser opens. Original: z6d."
  [db {:keys [source file-id template-id parent-id title] :as opts}]
  (-> db
      (assoc ::root (cond-> {:source source :file-id file-id :parent-id parent-id :title title}
                      template-id (assoc :template-id-to-preview template-id)
                      (:query opts) (assoc :query (:query opts))))
      (userevent/track :opened-template-browser {:source source})))

(flow/reg-event ::init init)

(defn teardown
  "The browser closed. Original: D6d."
  [db]
  (dissoc db ::root))

(defn set-query
  "Asks for something else; the preview, if any, goes. Original: r6d."
  [db query]
  (-> db (assoc-in [::root :query] query) (update ::root dissoc :template-id-to-preview)))

(flow/reg-event ::set-query set-query)

(defn preview-template
  "Shows template `template-id`, or the results again for nil. Original: q6d."
  [db template-id]
  (if template-id
    (assoc-in db [::root :template-id-to-preview] template-id)
    (update db ::root dissoc :template-id-to-preview)))

(flow/reg-event ::preview-template preview-template)

(defn track-filter
  "Original: the :filter usage event."
  [db query]
  (userevent/track db :filter-templates {:source (get-in db [::root :source]) :filter (:type query)}))

(flow/reg-event ::track-filter track-filter)

(defn track-search-clear
  "Original: p6d."
  [db]
  (userevent/track db :search-clear {:source (get-in db [::root :source])}))

(flow/reg-event ::track-search-clear track-search-clear)

(defn track-button-click
  "Original: F6d."
  [db {:keys [name]}]
  (userevent/track db :button-click {:context :template-browser :name name}))

(flow/reg-event ::track-button-click track-button-click)

(defn close
  "Original: G6d."
  [db]
  (-> (root/close-modal db) teardown))

(flow/reg-event ::close close)

(defn use-template
  "Puts template `template-id` into the file the browser was opened for, or makes a
  new file of it; `without-tips?` leaves out its tips. Original: e7d."
  [db {:keys [template-id without-tips?]}]
  (let [{:keys [file-id parent-id title source]} (get-in db [::root])]
    (-> (if file-id
          (importer/import-template db {:file-id file-id :template-id template-id :without-tips? without-tips?
                                        :source source})
          (importer/create-from-template db {:parent-id (or parent-id (template/default-parent-id db)) :title title
                                             :template-id template-id :without-tips? without-tips? :source source}))
        (userevent/track :use-template {:source (get-in db [::root :source])})
        close)))

(flow/reg-event ::use-template use-template)

(defn close-and-go-to-library
  "The My templates button: the browser closes and the library of templates
  opens. Original: H6d."
  [db]
  (let [library (template/library-folder db)]
    (cond-> (close db)
      library (red.router/go (flow/sub db :items.url/labeled-route library)))))

(flow/reg-event ::close-and-go-to-library close-and-go-to-library)
