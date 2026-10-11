(ns items.views.meta
  "Item icons shown in lists (original: items.views.meta, $W.hU/$W.yY)."
  (:require [clojure.string :as str]
            [icon.views :as icon-views]
            [items.icon.state :as icon-state]
            [items.model :as model]
            [uni.core :refer [css cx]]))

(defmulti icon-name
  "The icon an item shows, by item type: its own, else its type's. Original:
  items.views.meta/icon-name (sXd), by default $W.Ao."
  :item-type)
(defmethod icon-name :default [item] (icon-state/icon-name item))

(defmulti icon-color
  "The icon color, by item type. Original: items.views.meta/icon-color (tXd), by
  default $W.Co."
  :item-type)
(defmethod icon-color :default [item] (icon-state/item-color item))

;; Rendering an item's icon (hXd): the icon library's icon (see icon.state). (The original's
;; item icons are its icon library's only: emoji are for text and reactions.)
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
