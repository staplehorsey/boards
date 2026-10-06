(ns items.views.meta
  "Item icons shown in lists (original: items.views.meta, $W.hU/$W.yY)."
  (:require [clojure.string :as str]
            [icon.views :as icon-views]
            [items.model :as model]
            [uni.core :refer [css cx]]))

(defmulti icon-name "The icon an item shows, by item type (nil: none)." :item-type)
(defmethod icon-name :default [item] (get-in item [:data :icon-name]))

(defmulti icon-color "The icon color, by item type." :item-type)
(defmethod icon-color :default [item] (get-in item [:data :color]))

;; Rendering a chosen icon (hXd): the icon library's icon (see icon.state). Emoji icons aren't ported.
(defn- icon-glyph [{:keys [icon-name color size elevated? style class]}]
  [icon-views/glyph {:icon-name icon-name :color color :size size :elevated? elevated? :style style :class class}])

(defn icon-frame
  "A fixed-size box holding an item's icon (empty when it has none)."
  [{:keys [icon-name aria-hidden? color ref svg-style elevated? size style svg-class class padding]
    :or {size 16 padding 2}}]
  [:span {:class (cx (css :display :flex :flex-shrink 0) class)
          :aria-hidden aria-hidden?
          :ref ref
          :style (merge {:width (+ size padding padding) :height (+ size padding padding) :padding padding} style)}
   (when icon-name
     [icon-glyph {:class (cx (css :display :block) svg-class) :color color :size size :elevated? elevated? :style svg-style :icon-name icon-name}])])

(defn item-icon
  ([item] (item-icon item nil))
  ([item props]
   [icon-frame (assoc props :color (or (:color props) (icon-color item)) :icon-name (icon-name item))]))

(defmulti default-icon-name
  "The icon an item shows when it has none of its own. Original: YSa
  (items.model), read through $W.Ao."
  :item-type)
(defmethod default-icon-name :default [item] (get-in item [:data :icon-name]))
(defmethod default-icon-name :section [item] (or (get-in item [:data :icon-name]) "lock"))
(defmethod default-icon-name :trash [item] (or (get-in item [:data :icon-name]) "wx-trash"))
;; Original: YSa :multipage (the template library's "wx-templates-v2" doesn't apply).
(defmethod default-icon-name :multipage [item] (or (get-in item [:data :icon-name]) "wx-boards-folder-tabbed"))
(defmethod default-icon-name :folder [item] (or (get-in item [:data :icon-name]) "wx-boards-folder"))
;; Original: the file meta's :icon-name, else "file-text".
(defmethod default-icon-name :file [item] (or (get-in item [:data :icon-name]) "file-text"))

(def ^:private title-colors
  "Original: bTe."
  {:base "var(--us-fg-base-3a2db074)" :base-elevated "var(--us-fg-base-elevated-88b39708)"
   :subtler "var(--us-fg-subtler-5522f09d)" :subtler-elevated "var(--us-fg-subtler-elevated-3c229205)"})

(defn untitled?
  "Original: $W.lRa."
  [item]
  (str/blank? (model/item-label item)))

(defn title-color
  "An item title's color: untitled items are dimmed. Original: nCe."
  [item elevated?]
  (let [dimmed? (untitled? item)]
    (title-colors (cond (and dimmed? elevated?) :subtler-elevated dimmed? :subtler elevated? :base-elevated :else :base))))

(defn display-label
  "The label, or \"untitled\". Original: $W.jo."
  [item]
  (if (untitled? item) "untitled" (model/item-label item)))
