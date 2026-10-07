(ns board.share.views.download
  "Download in the export dialog. Original: board.share.views.download
  (download-image; $ei, Yei, main.js:348503-348528)."
  (:require [board.share.out :as out]
            [board.share.state.copy :as copy]
            [board.share.zip :as zip]
            [board.share.state.core :as core]
            [items.state :as items]
            [items.state.select]
            [items.views.meta :as meta]
            [uni.flow :as flow]))

(defn file-name
  "The board's title, then the frame's name, @2x for the double size and the
  extension. Original: Yei."
  ([db] (file-name db nil))
  ([db {:keys [name ext]}]
   (let [title (meta/display-label (items/get-item db (flow/sub db :items.state.select/item-id)))
         size (flow/sub db ::core/size)]
     (str title (when (seq name) (str " - " name)) (when (< 1 size) (str "@" size "x")) (or ext ".png")))))

(defn- save! [^js blob filename]
  (let [url (js/URL.createObjectURL blob)
        a (js/document.createElement "a")]
    (set! (.-href a) url)
    (set! (.-download a) filename)
    (.appendChild js/document.body a)
    (.click a)
    (.remove a)
    (js/setTimeout #(js/URL.revokeObjectURL url) 10000)))

(defn download-image
  "Saves the image as shown. Original: download-image ($ei)."
  [db]
  (let [filename (file-name db)
        children (items/children db (flow/sub db :items.state.select/item-id))
        opts (copy/render-opts db)]
    (js/setTimeout
     (fn []
       (-> (out/render-image children opts)
           (.then (fn [blob] (when blob (save! blob filename))))
           (.catch #(js/console.error "Error creating board image" %))))
     0)
    db))

(flow/reg-event ::download-image download-image)

(defn- frame-name [frame] (let [t (get-in frame [:data :text])] (if (string? t) t "")))

(defn frames-to-export
  "The frames the dialog exports, bottom first: the selected ones with
  \"Selection only\", else all. Original: the frames of dfi."
  [db]
  (let [children (items/children db (flow/sub db :items.state.select/item-id))
        selected (when (flow/sub db ::core/selection-only?) (core/selected-frame-ids db children))]
    (cond->> (filter #(= :frame (get-in % [:data :object-type])) (out/drawable-objects children))
      selected (filter #(contains? selected (:item-id %))))))

(defn- frame-opts [db children frame]
  {:ids (core/with-descendants children (:item-id frame))
   :scale (flow/sub db ::core/size)
   :max-pixels 268435456
   :transparent? true
   :frames? true
   :content-only? (flow/sub db ::core/frames-content-only?)
   :watermark? (out/watermark? db)
   :progress #(flow/dispatch ::core/set-download-current % :quiet)
   :color-mapping (out/color-mapping db (flow/sub db :items.state.select/item-id))})

(defn download-frames
  "Renders each frame to a PNG, one after the other, and saves the one image or
  a zip of them. Original: dfi with afi (one frame) and cfi (a zip)."
  [db]
  (let [board-id (flow/sub db :items.state.select/item-id)
        children (items/children db board-id)
        frames (vec (frames-to-export db))
        opts (mapv #(frame-opts db children %) frames)
        name-of (fn [i] (file-name db {:name (frame-name (nth frames i))}))
        zip-name (file-name db {:ext ".zip"})
        title (meta/display-label (items/get-item db board-id))
        size (flow/sub db ::core/size)
        failed! (fn [e]
                  (js/console.error "Error creating board image" e)
                  (flow/dispatch ::core/set-download nil)
                  (flow/dispatch ::core/set-export-error? true))
        done! (fn [] (flow/dispatch ::core/set-download nil))]
    (when (seq frames)
      (js/setTimeout
       (fn []
         (if (= 1 (count frames))
           (-> (out/render-image children (first opts))
               (.then (fn [blob] (when-not blob (throw (js/Error. "no image"))) (save! blob (name-of 0)) (done!)))
               (.catch failed!))
           (letfn [(step [i files]
                     (if (< i (count frames))
                       (-> (out/render-image children (nth opts i))
                           (.then (fn [blob]
                                    (when-not blob (throw (js/Error. "no image")))
                                    (flow/dispatch ::core/set-download {:total (count frames) :done (inc i) :current 0})
                                    (step (inc i)
                                          (conj files [(str title (let [n (frame-name (nth frames i))] (when (seq n) (str " " n)))
                                                            (when (< 1 size) (str "@" size "x")) " (" (inc i) ").png")
                                                       blob]))))
                           (.catch failed!))
                       (-> (zip/blob files)
                           (.then (fn [blob] (save! blob zip-name) (done!)))
                           (.catch failed!))))]
             (step 0 []))))
       0))
    (cond-> (assoc db ::core/export-error? false)
      (seq frames) (assoc ::core/download {:total (count frames) :done 0 :current 0}))))

(flow/reg-event ::download-frames download-frames)
