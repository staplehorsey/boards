(ns local.sync.assets
  "Uploaded files (images, attachments) of synced boards (local.sync;
  docs/DISTRIBUTION.md, \"Sync of local boards\").

  The library keeps an upload in IndexedDB under its id and refers to it as
  `/local/assets/<id>` (and attachments by their `:attachment-id`); a
  server keeps it at `/assets/<id>`. The id is the same on both sides:

  - Going up, a write's data says `/assets/<id>`, and each file it refers to
    that the server doesn't have yet is uploaded first, under the same id
    (attachment.initiate-upload, one part, attachment.complete-upload).
  - Coming down, the server's `/assets/<id>` (relative or on that server)
    reads `/local/assets/<id>` here, and each file the library doesn't have is
    downloaded into it first, so the board draws it at once."
  (:require [clojure.string :as str]
            [local.browser-db :as browser-db]
            [local.remote :as remote]))

(def ^:private uuid-src "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

;; Not `<id>.thumbnail` and the like: those are the library's own extras.
(def ^:private local-url-re (js/RegExp. (str "/local/assets/(" uuid-src ")(?![.\\w-])") "g"))

(defn- escape-re [s] (str/replace s #"[.*+?^${}()|\[\]\\/]" "\\$&"))

(defn- server-url-re [server]
  ;; The server's own absolute URL, or a relative one (not another host's, not /local/assets).
  (js/RegExp. (str "(?:" (escape-re (str server)) "|(?<![\\w/.:-]))/assets/(" uuid-src ")(?![.\\w-])") "g"))

(defn to-server
  "Data text (transit) with the library's upload URLs as the server's."
  [text]
  (.replace (str text) local-url-re "/assets/$1"))

(defn to-local
  "Data text (transit) from `server` with its upload URLs as the library's."
  [text server]
  (.replace (str text) (server-url-re server) "/local/assets/$1"))

(defn referenced
  "The upload ids (lower-case strings) data `x` refers to: in
  `/local/assets/<id>` URLs, and as `:attachment-id`."
  [x]
  (let [out (volatile! #{})]
    (letfn [(walk [v]
              (cond
                (map? v) (doseq [[k e] v]
                           (when (and (= :attachment-id k) (or (uuid? e) (string? e)))
                             (vswap! out conj (str/lower-case (str e))))
                           (walk e))
                (coll? v) (run! walk v)
                (string? v) (doseq [[_ id] (re-seq (re-pattern (str "/local/assets/(" uuid-src ")(?![.\\w-])")) v)]
                              (vswap! out conj (str/lower-case id)))
                :else nil))]
      (walk x))
    @out))

;; ---------------------------------------------------------------------------
;; Moving files

(defn- auth-headers []
  #js {"authorization" (str "Bearer " (:token @remote/connection))})

(defn- on-server?
  "Whether the server has upload `id` (and lets this account read it)."
  [id]
  (-> (js/fetch (str (:server @remote/connection) "/assets/" id)
                #js {:method "HEAD" :credentials "omit" :mode "cors" :headers (auth-headers)})
      (.then #(.-ok ^js %))
      (.catch (constantly false))))

(defn upload!
  "Uploads the library's file `id` to the connected server's `workspace-id`,
  for item `item-id`. A promise of :uploaded, :missing (the library doesn't
  have it) or rejects with ex-info {:status :body}."
  [id workspace-id item-id]
  (-> (browser-db/get-value "assets" id)
      (.then
       (fn [^js blob]
         (if-not blob
           :missing
           (-> (on-server? id)
               (.then
                (fn [there?]
                  (if there?
                    :uploaded
                    (-> (remote/call! "attachment.initiate-upload"
                                      {:workspace-id workspace-id :attachment-id (uuid id) :item-id item-id
                                       :content-type (or (not-empty (.-type blob)) "application/octet-stream")
                                       :file-name "file" :file-size (.-size blob) :num-of-parts 1})
                        (.then (fn [{:keys [parts]}]
                                 (js/fetch (:url (first parts)) #js {:method "PUT" :credentials "omit" :mode "cors" :body blob})))
                        (.then (fn [^js res]
                                 (when-not (.-ok res)
                                   (throw (ex-info "upload failed" {:status (.-status res) :body {:message (str "Uploading a file failed (" (.-status res) ")")}})))
                                 (remote/call! "attachment.complete-upload" {:workspace-id workspace-id :attachment-id (uuid id)})))
                        (.then (constantly :uploaded))))))))))))

(defn download!
  "Copies upload `id` from the connected server into the library, unless it
  is there already. A promise of true when the library has it."
  [id]
  (-> (browser-db/get-value "assets" id)
      (.then (fn [blob]
               (if blob
                 true
                 (-> (js/fetch (str (:server @remote/connection) "/assets/" id)
                               #js {:credentials "omit" :mode "cors" :headers (auth-headers)})
                     (.then (fn [^js res] (if (.-ok res) (.blob res) (throw (js/Error. (str "status " (.-status res)))))))
                     (.then (fn [blob] (-> (browser-db/put-value "assets" id blob) (.then (constantly true)))))))))
      (.catch (fn [e] (js/console.warn "Could not download upload" id e) false))))

(defn download-all!
  "Downloads the uploads `ids` the library doesn't have (a few at a time)."
  [ids]
  (reduce (fn [p batch] (.then p (fn [_] (js/Promise.all (to-array (map download! batch))))))
          (js/Promise.resolve nil)
          (partition-all 4 ids)))
