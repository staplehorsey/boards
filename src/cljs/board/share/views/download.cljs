(ns board.share.views.download
  "Download in the export dialog. Original: board.share.views.download
  (download-image; $ei, Yei, main.js:348503-348528)."
  (:require [board.share.out :as out]
            [board.share.state.copy :as copy]
            [board.share.state.core :as core]
            [items.state :as items]
            [items.state.select]
            [items.views.meta :as meta]
            [uni.flow :as flow]))

(defn file-name
  "The board's title, then @2x for the double size. Original: Yei."
  [db]
  (let [title (meta/display-label (items/get-item db (flow/sub db :items.state.select/item-id)))
        size (flow/sub db ::core/size)]
    (str title (when (< 1 size) (str "@" size "x")) ".png")))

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
