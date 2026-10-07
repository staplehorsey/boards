(ns board.attachment.upload
  "Reading a picked file and sending it to the store: the file's image or
  video info with its thumbnail, then the service calls that upload it.
  Original: the upload pipeline of $W.uwd (main.js:225583) with its steps:
  cRb / eRb (image info), Ogd (a video's poster frame), Vvd
  (attachment.initiate-upload), the part uploads, the completion
  (attachment.complete-upload) and xC (a thumbnail's bucket.presign).
  The service calls are answered by the server, or by the browser's own
  store without one (app.api/service!)."
  (:require [app.api :as api]
            [board.attachment.model :as model]
            [clojure.string :as str]
            [items.state.select]
            [local.browser-db :as browser-db]
            [uni.flow :as flow]))

(def part-size
  "A file goes up in parts this big. Original: Rvd."
  (* 10 1024 1024))

(def max-image-side
  "Images bigger than this on a side are refused. Original: fRb."
  32000)

(defn- workspace-params
  "The workspace, and the open board or doc: the item an upload belongs to, whose
  access decides who reads the file (as in a drive)."
  []
  (when (api/server-mode?)
    (let [db @flow/app-db]
      (cond-> {:workspace-id (:active-workspace-id db)}
        (flow/sub db :items.state.select/item-id) (assoc :item-id (flow/sub db :items.state.select/item-id))))))

(def ^:private local-prefix "/local/assets/")

(declare put-remote!)

(defn put!
  "A promise of `body` stored at `url`: a server's upload URL, or the
  browser's own store (no server, nor a service worker in the desktop app)."
  [url body content-type]
  (if (str/starts-with? url local-prefix)
    (browser-db/put-value "assets" (subs url (count local-prefix)) (js/Blob. #js [body] #js {:type content-type}))
    (put-remote! url body content-type)))

(defn- put-remote!
  [url body content-type]
  (-> (js/fetch url #js {:method "PUT" :body body :headers #js {"Content-Type" content-type} :credentials "same-origin"})
      (.then (fn [^js res]
               (if (.-ok res)
                 res
                 (throw (ex-info "upload failed" {:status (.-status res)})))))))

(defn- ->error-code
  "What went wrong with an upload, as the original names it: the response
  status of the failed call (the limits are 402 and 413), else :error."
  [e]
  (let [{:keys [status body]} (ex-data e)]
    (cond (= 413 status) :attachment-size-limit
          (and (= 402 status) (re-find #"torage" (str (:message body)))) :attachment-storage-limit
          (= 402 status) :attachment-storage-limit
          :else (or (:code (ex-data e)) (if (number? status) status :error)))))

;; ---------------------------------------------------------------------------
;; What is in the file

(defn- load-image
  "A promise of an <img> showing `blob` (and its object URL, still alive)."
  [^js blob]
  (js/Promise.
   (fn [resolve reject]
     (let [url (js/URL.createObjectURL blob)
           img (js/Image.)]
       (set! (.-onload img) #(resolve [img url]))
       (set! (.-onerror img) (fn [] (js/URL.revokeObjectURL url) (reject (ex-info "Could not get image info" {:code :image-info}))))
       (set! (.-src img) url)))))

(defn- canvas-of
  "A canvas with `source` (an image or video) drawn at `width` x `height`."
  [source width height]
  (let [canvas (js/document.createElement "canvas")]
    (set! (.-width canvas) width)
    (set! (.-height canvas) height)
    (.drawImage (.getContext canvas "2d") source 0 0 width height)
    canvas))

(defn- ->blob [^js canvas type quality]
  (js/Promise. (fn [resolve _] (.toBlob canvas resolve type quality))))

(defn- has-alpha?
  "Whether any pixel of `source` is not opaque (looked at in a thumbnail-sized
  copy)."
  [source width height]
  (let [scale (min 1 (/ 128 (max width height)))
        w (max 1 (js/Math.round (* width scale)))
        h (max 1 (js/Math.round (* height scale)))
        data (.-data (.getImageData (.getContext (canvas-of source w h) "2d") 0 0 w h))]
    (loop [i 3]
      (cond (>= i (.-length data)) false
            (< (aget data i) 255) true
            :else (recur (+ i 4))))))

(def ^:private as-is-types
  "Images that are their own thumbnail (animated or vector). Original: Nud."
  #{"image/gif" "image/apng" "image/svg+xml"})

(def ^:private max-thumbnail-side 10000)

(defn image-info
  "A promise of {:natural-size :transparent? :thumbnail} for image file
  `file`: the thumbnail is a webp of it (the file itself when it is animated
  or vector), or rejects with :image-dimension-limit. Original: cRb / kRb."
  [^js file]
  (-> (load-image file)
      (.then
       (fn [[^js img url]]
         (let [width (.-naturalWidth img)
               height (.-naturalHeight img)
               type (model/mime-type-of file)]
           (if (or (> width max-image-side) (> height max-image-side))
             (do (js/URL.revokeObjectURL url)
                 (throw (ex-info "Image exceeds maximum dimensions" {:code :image-dimension-limit :width width :height height :mime-type type})))
             (let [transparent? (cond (= "image/svg+xml" type) true
                                      (contains? #{"image/jpeg"} type) false
                                      :else (try (has-alpha? img width height) (catch :default _ false)))
                   scale (min 1 (/ max-thumbnail-side (max width height)))
                   thumbnail (if (or (contains? as-is-types type) (zero? width) (zero? height))
                               (js/Promise.resolve file)
                               (-> (->blob (canvas-of img (js/Math.round (* width scale)) (js/Math.round (* height scale))) "image/webp" 0.8)
                                   (.then (fn [blob] (if (and blob (= "image/webp" (.-type blob))) blob file)))
                                   (.catch (fn [_] file))))]
               (.then thumbnail
                      (fn [thumbnail]
                        (js/URL.revokeObjectURL url)
                        {:natural-size {:width width :height height}
                         :transparent? transparent?
                         :thumbnail thumbnail})))))))))

(defn video-info
  "A promise of {:natural-size :thumbnail} for video file `file`: the size and
  a jpeg of its first frame. Original: Ogd (with Qud)."
  [^js file]
  (js/Promise.
   (fn [resolve reject]
     (let [url (js/URL.createObjectURL file)
           video (js/document.createElement "video")]
       (set! (.-muted video) true)
       (set! (.-preload video) "auto")
       (.addEventListener video "error"
                          (fn []
                            (js/URL.revokeObjectURL url)
                            (reject (ex-info "Failed to load video" {:code :video-info}))))
       (.addEventListener video "loadeddata"
                          (fn []
                            (let [width (.-videoWidth video)
                                  height (.-videoHeight video)]
                              (-> (->blob (canvas-of video width height) "image/jpeg" 0.8)
                                  (.then (fn [thumbnail]
                                           (js/URL.revokeObjectURL url)
                                           (resolve {:natural-size {:width width :height height} :thumbnail thumbnail})))
                                  (.catch (fn [e] (js/URL.revokeObjectURL url) (reject e)))))))
       (set! (.-src video) url)))))

;; ---------------------------------------------------------------------------
;; Uploading

(defn upload-thumbnail!
  "A promise of the address of `blob`, stored as a thumbnail. Original: xC."
  [^js blob]
  (let [type (or (not-empty (.-type blob)) "application/octet-stream")]
    (-> (api/service! "bucket.presign" (merge {:content-type type} (workspace-params)))
        (.then (fn [{:keys [upload-url url]}]
                 (-> (put! upload-url blob type) (.then (constantly url))))))))

(defn initiate!
  "A promise of the upload URLs of file `file` (one per part). Original: Vvd."
  [^js file attachment-id]
  (-> (api/service! "attachment.initiate-upload"
                    (merge {:attachment-id attachment-id
                            :content-type (model/mime-type-of file)
                            :file-name (.-name file)
                            :file-size (.-size file)
                            :num-of-parts (max 1 (js/Math.ceil (/ (.-size file) part-size)))}
                           (workspace-params)))
      (.then (fn [{:keys [parts attachment-id] :as reply}]
               {:parts (sort-by :part-number parts)
                :attachment-id (or attachment-id (:attachment-id reply))}))))

(defn upload-parts!
  "A promise of the parts of `file` stored at their URLs, in turn;
  `on-progress` is called with the fraction stored so far."
  [^js file parts on-progress]
  (let [type (model/mime-type-of file)
        total (.-size file)]
    (reduce (fn [done {:keys [part-number url]}]
              (.then done
                     (fn [_]
                       (-> (put! url (.slice file (* (dec part-number) part-size) (min total (* part-number part-size)) type) type)
                           (.then (fn [_] (when on-progress (on-progress (/ (min total (* part-number part-size)) (max 1 total))))))))))
            (js/Promise.resolve nil) parts)))

(defn complete!
  "A promise of the upload being finished. Original: the completion call."
  [attachment-id]
  (api/service! "attachment.complete-upload" (merge {:attachment-id attachment-id} (workspace-params))))

(defn download-url
  "A promise of the address to download attachment `attachment-id` from.
  Original: wwd (attachment.download)."
  [attachment-id]
  (-> (api/service! "attachment.download" (merge {:attachment-id attachment-id} (workspace-params)))
      (.then (fn [body] (:url body)))))

(defn save-as!
  "Saves what lies at `url` as file `name`. Original: $W.NNg."
  [url name]
  (let [a (js/document.createElement "a")]
    (set! (.-href a) url)
    (set! (.-download a) (or name "file"))
    (js/document.body.appendChild a)
    (.click a)
    (.remove a)))

(defn download!
  "Saves the file of `attachment` under its name. Original: PNg."
  [{:keys [attachment-id file-name]}]
  (-> (download-url attachment-id)
      (.then #(save-as! % file-name))
      (.catch #(js/console.warn "Could not get the file" %))))

(defn error-code [e] (->error-code e))
