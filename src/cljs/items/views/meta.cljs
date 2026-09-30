(ns items.views.meta
  "Item icons shown in lists (original: items.views.meta, $W.hU/$W.yY)."
  (:require [uni.core :refer [css cx]]))

(defmulti icon-name "The icon an item shows, by item type (nil: none)." :item-type)
(defmethod icon-name :default [item] (get-in item [:data :icon]))

(defmulti icon-color "The icon color, by item type." :item-type)
(defmethod icon-color :default [item] (get-in item [:data :icon-color]))

;; TODO(port): rendering a chosen icon (hXd, icon library + emoji).
(defn- icon-glyph [_] nil)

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
