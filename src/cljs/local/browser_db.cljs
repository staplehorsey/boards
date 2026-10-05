(ns local.browser-db
  "On-device storage: IndexedDB database `boards-browser-v1` with two stores,
  `state` (the library document under key \"document\") and `assets` (binary
  uploads by id). Shares its layout with the service worker (public/sw.js).

  On first open, a library found in an earlier `*-browser-v1` database is
  copied in. The earlier database is left in place as a recovery copy.")

(def database-name "boards-browser-v1")

(defn- request->promise [^js request]
  (js/Promise. (fn [resolve reject]
                 (set! (.-onsuccess request) #(resolve (.-result request)))
                 (set! (.-onerror request) #(reject (.-error request))))))

(defn valid-document? [^js doc]
  (and doc (= 1 (.-format doc)) (string? (.-data doc)) (string? (.-selected doc))))

(defn- open-db [name]
  (let [request (js/indexedDB.open name 1)]
    (set! (.-onupgradeneeded request)
          (fn [] (let [db (.-result request)]
                   (.createObjectStore db "state")
                   (.createObjectStore db "assets"))))
    (request->promise request)))

(defn- transaction
  "Runs `operation` (fn [tx done]) in a transaction; resolves with the value
  passed to `done` once the transaction commits."
  [^js db stores mode operation]
  (js/Promise.
   (fn [resolve reject]
     (let [tx (.transaction db (clj->js stores) mode)
           result (volatile! nil)
           fail #(reject (or (.-error tx) (js/Error. "Browser storage transaction failed")))]
       (set! (.-oncomplete tx) #(resolve @result))
       (set! (.-onerror tx) fail)
       (set! (.-onabort tx) fail)
       (operation tx #(vreset! result %))))))

(defn- read-library [^js db]
  (let [tx (.transaction db #js ["state" "assets"])]
    (-> (js/Promise.all #js [(request->promise (.get (.objectStore tx "state") "document"))
                             (request->promise (.getAllKeys (.objectStore tx "assets")))
                             (request->promise (.getAll (.objectStore tx "assets")))])
        (.then (fn [[doc ks vs]] {:document doc :keys ks :values vs})))))

(defn- migrate
  "Copies the newest library from earlier on-device databases, discovered by
  schema, when this database has no document yet."
  [^js db]
  (-> (transaction db ["state"] "readonly" (fn [tx done] (-> (request->promise (.get (.objectStore tx "state") "document")) (.then done))))
      (.then
       (fn [current]
         (if (or current (not (.-databases js/indexedDB)))
           db
           (-> (js/indexedDB.databases)
               (.then (fn [entries]
                        (js/Promise.all
                         (for [^js entry entries
                               :let [name (.-name entry)]
                               :when (and name (not= name database-name) (.endsWith name "-browser-v1"))]
                           (-> (request->promise (js/indexedDB.open name))
                               (.then (fn [^js previous]
                                        (if (and (.contains (.-objectStoreNames previous) "state")
                                                 (.contains (.-objectStoreNames previous) "assets"))
                                          (-> (read-library previous) (.finally #(.close previous)))
                                          (do (.close previous) nil)))))))))
               (.then (fn [copies]
                        (let [copies (->> copies (filter #(valid-document? (:document %)))
                                          (sort-by #(- (or (.-revision ^js (:document %)) 0))))]
                          (if (empty? copies)
                            db
                            (-> (transaction db ["state" "assets"] "readwrite"
                                             (fn [^js tx _]
                                               (.put (.objectStore tx "state") (:document (first copies)) "document")
                                               (doseq [{:keys [keys values]} copies
                                                       [k v] (map vector keys values)]
                                                 (.put (.objectStore tx "assets") v k))))
                                (.then (constantly db)))))))))))))

(defonce ^:private database (atom nil))

(defn- db []
  (or @database (reset! database (-> (open-db database-name) (.then migrate)))))

(defn get-value [store key]
  (-> (db) (.then #(transaction % [store] "readonly"
                                (fn [tx done] (-> (request->promise (.get (.objectStore tx store) key)) (.then done)))))))

(defn put-value [store key value]
  (-> (db) (.then #(transaction % [store] "readwrite" (fn [tx _] (.put (.objectStore tx store) value key))))))

(defn- stored-parts
  "A promise of the parts of upload `id` (stored as id.part-1, id.part-2 …)."
  [id]
  (letfn [(more [n parts]
            (-> (get-value "assets" (str id ".part-" n))
                (.then (fn [part] (if part (more (inc n) (conj parts part)) parts)))))]
    (more 1 [])))

(defn complete-upload
  "Joins the parts of upload `id` into the asset `id` and drops them (once;
  an asset already there is left alone). Rejects when no part was stored.
  Original: browserDB.complete (src/browser-db.js)."
  [id]
  (-> (get-value "assets" id)
      (.then (fn [existing]
               (when-not existing
                 (-> (stored-parts id)
                     (.then (fn [parts]
                              (when (empty? parts) (throw (js/Error. "Missing uploaded parts")))
                              (-> (db)
                                  (.then #(transaction % ["assets"] "readwrite"
                                                       (fn [^js tx _]
                                                         (let [store (.objectStore tx "assets")]
                                                           (.put store (js/Blob. (to-array parts) #js {:type (.-type ^js (first parts))}) id)
                                                           (dotimes [i (count parts)]
                                                             (.delete store (str id ".part-" (inc i)))))))))))))))))

(defn save-document
  "Stores `doc` unless a newer revision is already saved (another tab)."
  [^js doc]
  (-> (db) (.then #(transaction % ["state"] "readwrite"
                                (fn [^js tx _]
                                  (let [store (.objectStore tx "state")
                                        request (.get store "document")]
                                    (set! (.-onsuccess request)
                                          (fn [] (if (> (some-> (.-result request) .-revision) (.-revision doc))
                                                   (.abort tx)
                                                   (.put store doc "document"))))))))))

(defn assets
  "All stored assets as [{:id :blob}], excluding partial uploads."
  []
  (-> (db) (.then #(transaction % ["assets"] "readonly"
                                (fn [tx done]
                                  (let [result #js []
                                        request (.openCursor (.objectStore tx "assets"))]
                                    (set! (.-onsuccess request)
                                          (fn [] (if-let [cursor (.-result request)]
                                                   (do (when-not (.includes (str (.-key cursor)) ".part-")
                                                         (.push result #js {:id (.-key cursor) :blob (.-value cursor)}))
                                                       (.continue cursor))
                                                   (done result))))))))))

(defn restore
  "Replaces the document and adds `assets` (#js [{:id :blob}]) in one transaction."
  [doc assets]
  (-> (db) (.then #(transaction % ["state" "assets"] "readwrite"
                                (fn [^js tx _]
                                  (.put (.objectStore tx "state") doc "document")
                                  (doseq [^js asset assets] (.put (.objectStore tx "assets") (.-blob asset) (.-id asset))))))))
