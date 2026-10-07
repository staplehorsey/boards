(ns board.image.state
  "The Image tool, which opens the board's image picker. Original:
  board.image.state (the :image pri-tool, main.js:490617) and dcn
  (main.js:490663).
  Adding and replacing pictures is board.attachment.state (an image is an
  :attachment object; a picture dropped or picked with an attachment selected
  replaces it).
  Cropping is board.image.crop (state and views)."
  (:require [board.attachment.model :as model]
            [board.attachment.state :as attachment]
            [board.movable.state.add :as add]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.tool.state :as tool]
            [items.state :as items]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :image [k]
  {:key k :type :image :icon :image-outline-20 :cursor add/crosshair-cursor :tooltip "Upload image" :shortcut ["I"]})

(defn pick-image!
  "Original: dcn. (Without attachments enabled the original shows a notice
  instead; locally they always are.)"
  [vk]
  (attachment/pick-files! vk :type :image)
  true)

(defn- update-picture
  "Object `id` with (f object & args), drawn again and saved."
  [db id f & args]
  (if-let [object (items/get-item db id)]
    (upd/update-object db (render/render-object (apply f object args) (placeholder/render-context db (:parent-id object))))
    db))

(defn toggle-frame
  "Puts the frame of picture `id` on or off. Original: board.image.state/toggle-frame (KRg)."
  [db id on?]
  (update-picture db id model/with-frame on?))

(flow/reg-event ::toggle-frame toggle-frame)

(defn reset-scale
  "Gives picture `id` its own size again. Original: board.image.state/reset-scale (LRg)."
  [db id]
  (update-picture db id model/scaled-to-100))

(flow/reg-event ::reset-scale reset-scale)
