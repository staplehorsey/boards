(ns local.browser-db
  "On-device storage: IndexedDB database `boards-browser-v1` with two stores,
  `state` (the library document under key \"document\") and `assets` (binary
  uploads by id). Shares its layout with the service worker (src/html/sw.js).")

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

(defonce ^:private database (atom nil))

(defn- db []
  (or @database (reset! database (open-db database-name))))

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
