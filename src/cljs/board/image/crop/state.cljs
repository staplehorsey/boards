(ns board.image.crop.state
  "Cropping an image. Original: board.image.crop.state (editing-image?,
  close-editing-image) and editor.image.crop.state.
  An image attachment keeps its crop as fractions of its picture
  (`:crop {:x :y :width :height}`, each 0 to 1; none: the whole picture). While
  cropping, the whole picture is shown where it would lie for the current crop
  (the object's rect is the crop's), a rect over it is dragged by its handles
  (board.image.crop.views), and applying makes the rect the object's and the
  rect's place in the picture its crop. Cancelling or Escape leaves the image
  as it was."
  (:require [board.attachment.model :as model]
            [board.image.crop.editing :as editing]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(def min-size "The smallest crop, in board units." 24)

(defn crop-of [object] (or (get-in object [:data :crop]) {:x 0 :y 0 :width 1 :height 1}))

(defn full-rect
  "Where the whole picture of `object` lies, given its crop and rect."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        c (crop-of object)
        fw (/ width (:width c))
        fh (/ height (:height c))]
    {:x (- x (* (:x c) fw)) :y (- y (* (:y c) fh)) :width fw :height fh}))

(defn croppable?
  "Whether `object` is an image attachment (a picture)."
  [object]
  (and (= :attachment (get-in object [:data :object-type]))
       (model/image? object)
       (some? (get-in (model/attachment object) [:metadata :thumbnail-url]))))

(defn start-crop
  "Starts cropping the image `object-id` of the board in `vk`."
  [db vk object-id]
  (let [object (get-in db [:items (:file-id vk) :woc :items object-id])]
    (if (and object (croppable? object))
      (assoc db editing/k {:file-id (:file-id vk) :object-id object-id
                           :full (full-rect object) :rect (get-in object [:data :rect])})
      db)))

(flow/reg-event ::start-crop start-crop)

(defn set-rect
  "The crop rect, kept inside the picture and at least `min-size`."
  [db rect]
  (if-let [{:keys [full]} (get db editing/k)]
    (let [w (min (:width full) (max min-size (:width rect)))
          h (min (:height full) (max min-size (:height rect)))
          x (min (- (+ (:x full) (:width full)) w) (max (:x full) (:x rect)))
          y (min (- (+ (:y full) (:height full)) h) (max (:y full) (:y rect)))]
      (assoc-in db [editing/k :rect] {:x x :y y :width w :height h}))
    db))

(flow/reg-event ::set-rect set-rect)

(defn close-editing-image
  "Stops cropping, keeping nothing. Original: close-editing-image."
  [db]
  (dissoc db editing/k))

(flow/reg-event ::close-editing-image close-editing-image)

(defn reset-crop
  "The crop rect covers the whole picture again."
  [db]
  (if-let [{:keys [full]} (get db editing/k)] (assoc-in db [editing/k :rect] full) db))

(flow/reg-event ::reset-crop reset-crop)

(defn apply-crop
  "Makes the crop rect the image's rect, and its place in the picture the crop."
  [db]
  (if-let [{:keys [file-id object-id full rect]} (get db editing/k)]
    (let [object (get-in db [:items file-id :woc :items object-id])
          crop {:x (/ (- (:x rect) (:x full)) (:width full))
                :y (/ (- (:y rect) (:y full)) (:height full))
                :width (/ (:width rect) (:width full))
                :height (/ (:height rect) (:height full))}
          whole? (every? (fn [[k v]] (< (js/Math.abs (- (get crop k) v)) 1e-6)) {:x 0 :y 0 :width 1 :height 1})
          object (-> object
                     (assoc-in [:data :rect] rect)
                     (cond-> whole? (update :data dissoc :crop)
                             (not whole?) (assoc-in [:data :crop] crop)))
          object (render/render-object object (placeholder/render-context db file-id))]
      (-> (undo/reg-checkpoint db)
          (upd/update-object object)
          (undo/reg-checkpoint :operation :undo/update)
          close-editing-image))
    db))

(flow/reg-event ::apply-crop apply-crop)
