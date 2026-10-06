(ns board.image.crop.editing
  "Whether an image is being cropped (board.image.crop.state), apart from
  the state that does the cropping so that the viewport and the context bar
  can ask without depending on the renderer. Original:
  board.image.crop.state/editing-image?."
  (:require [uni.flow :as flow]))

(def k "Where the crop being edited is kept in the db." :board.image.crop.editing/editing)

(flow/reg-sub ::editing (fn [db] (get db k)))
(flow/reg-sub ::editing-image?
              (fn [db vk] (let [e (get db k)] (boolean (and e (= (:file-id e) (:file-id vk)))))))
