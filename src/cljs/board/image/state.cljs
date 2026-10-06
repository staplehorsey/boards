(ns board.image.state
  "The Image tool, which opens the board's image picker. Original:
  board.image.state (the :image pri-tool, main.js:490617) and dcn
  (main.js:490663).
  Adding and replacing pictures is board.attachment.state (an image is an
  :attachment object; a picture dropped or picked with an attachment selected
  replaces it).
  TODO(port): cropping images (board.image.crop.state)."
  (:require [board.attachment.state :as attachment]
            [board.movable.state.add :as add]
            [board.tool.state :as tool]))

(defmethod tool/pri-tool :image [k]
  {:key k :type :image :icon :image-outline-20 :cursor add/crosshair-cursor :tooltip "Upload image" :shortcut ["I"]})

(defn pick-image!
  "Original: dcn. (Without attachments enabled the original shows a notice
  instead; locally they always are.)"
  [vk]
  (attachment/pick-files! vk :type :image)
  true)
