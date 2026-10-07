(ns editor.image.state
  "A doc's picture block (an :attachment block of an image): which one is
  selected, how it sits in the text (:fit \"text-left\" for the natural width at
  the left, nil for centered, \"text\" for the text's width), its :width in
  pixels when it was resized, the :crop-rect of the natural picture that shows
  ({:x :y :width :height}), whether its caption shows (:caption-visible?) and
  the caption itself (the block's text). Original: editor.image.state (resize,
  toggle-caption-visibility, reupload-image) and editor.image.crop.state."
  (:require [editor.core.views.input :as input]
            [uni.flow :as flow]))

(def ^:private page-vk {:page? true})

(flow/reg-sub ::selected (fn [db] (::selected db)))
(flow/reg-sub ::cropping (fn [db] (::cropping db)))
(flow/reg-sub ::lightbox (fn [db] (::lightbox db)))

(defn select
  "Picture block `block-id` of doc `editor-id` is the selected one."
  [db editor-id block-id]
  (assoc db ::selected {:editor-id editor-id :block-id block-id}))

(flow/reg-event ::select select)

(defn deselect [db] (dissoc db ::selected ::cropping))

(flow/reg-event ::deselect deselect)

(defn set-attrs
  "Gives block `block-id` of doc `editor-id` the attributes `attrs`; a nil value
  takes the attribute off."
  [db editor-id block-id attrs]
  (if-let [o (input/object db page-vk editor-id)]
    (if (get-in o [:data :content block-id])
      (let [change (fn [block] (reduce-kv (fn [b k v] (if (nil? v) (dissoc b k) (assoc b k v))) block attrs))]
        (-> (input/before-edit db o nil [[block-id 0] [block-id 0]])
            (input/save-object page-vk (update-in o [:data :content block-id] change))))
      db)
    db))

(flow/reg-event ::set-attrs set-attrs)

(defn set-caption
  "The caption of the block is `text`."
  [db editor-id block-id text]
  (if-let [o (input/object db page-vk editor-id)]
    (if (get-in o [:data :content block-id])
      (input/save-object db page-vk (assoc-in o [:data :content block-id :content] (if (seq text) [text] [])))
      db)
    db))

(flow/reg-event ::set-caption set-caption)

(defn start-crop [db editor-id block-id] (assoc db ::cropping {:editor-id editor-id :block-id block-id}))
(defn end-crop [db] (dissoc db ::cropping))

(flow/reg-event ::start-crop start-crop)
(flow/reg-event ::end-crop end-crop)

(defn expand
  "Shows picture block `block-id`'s picture in the lightbox."
  [db url name] (assoc db ::lightbox {:url url :name name}))

(defn collapse [db] (dissoc db ::lightbox))

(flow/reg-event ::expand expand)
(flow/reg-event ::collapse collapse)

(defn crop-of
  "The crop rect of `block` ({:x :y :width :height} of the natural picture),
  the whole picture when it was not cropped."
  [block {:keys [width height]}]
  (or (:crop-rect block) {:x 0 :y 0 :width width :height height}))
