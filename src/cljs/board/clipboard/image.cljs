(ns board.clipboard.image
  "The picture of what a copy put on the clipboard, for the apps that read the
  clipboard's HTML: the copy names an image, asks the service for a place to
  put it (imager.presign-object-request) and the objects are drawn and stored
  there while the clipboard's <img> points at it. Original: presign-imager-request
  (Dlf) and the <img src=\"/object/...\"> of qGg (main.js:270447, 306712)."
  (:require [app.api :as api]
            [board.clipboard.state]
            [board.attachment.upload :as upload]
            [board.share.out :as out]
            [items.state :as items]
            [uni.flow :as flow]))

(defn image-url
  "Where the image `image-id` is read."
  [image-id]
  (str js/location.origin (if (api/server-mode?) "/assets/" "/local/assets/") image-id))

(defn with-image
  "Clipboard `html` with the image `image-id` after it."
  [html image-id]
  (str html "<img src=\"" (image-url image-id) "\">"))

(def ^:private max-pixels (* 4096 4096))

(flow/reg-event :board.clipboard.state/presign-imager-request
                ;; Original: Dlf, whose service renders the objects.
                (fn [db board-id objects image-id]
                  (let [children (items/children db board-id)
                        ids (into #{} (map :item-id) objects)
                        mapping (out/color-mapping db board-id)
                        params (cond-> {:request-key image-id :item-id board-id}
                                 (api/server-mode?) (assoc :workspace-id (:active-workspace-id db)))]
                    (-> (api/service! "imager.presign-object-request" params)
                        (.then (fn [{:keys [upload-url]}]
                                 (-> (out/render-image children {:ids ids :scale 1 :max-pixels max-pixels :color-mapping mapping})
                                     (.then (fn [blob] (when blob (upload/put! upload-url blob "image/png")))))))
                        (.catch (fn [e] (js/console.warn "The image of the copy was not stored" e))))
                    db)))
