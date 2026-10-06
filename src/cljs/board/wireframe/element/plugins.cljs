(ns board.wireframe.element.plugins
  "The editor plugins of the wireframe form components (dropdown, group,
  input, slider, tag): their texts are edited looking as they are drawn, the
  label small and bold over the component, the text of an input or an option
  of a dropdown in its box's padding and colour. The tag's plugin has no
  styles. Original: the plugins board.wireframe.dropdown.state (i5l),
  .group.state (gek), .input.state (WLl), .slider.state (tjl) and
  .tag.state (jSk) and their block-css methods (main.js:505909, 506011,
  506124, 506550, whose styles are X$e, kzf with jzf, Yyf with Ryf, fii and
  iii)."
  (:require [board.editor.plugins :as editor-plugins]
            [board.text.layout :as layout]
            [board.wireframe.element.kit :as kit]
            [board.wireframe.element.objects :as objects]
            [clojure.string :as str]
            [editor.core.views.input :as input]
            [editor.plugin.views :as plugin-views]
            [theme.state]
            [uni.flow :as flow]))

(def dropdown-plugin {:id (keyword "board.wireframe.dropdown.state" "plugin")})
(def group-plugin {:id (keyword "board.wireframe.group.state" "plugin")})
(def input-plugin {:id (keyword "board.wireframe.input.state" "plugin")})
(def slider-plugin {:id (keyword "board.wireframe.slider.state" "plugin")})
(def tag-plugin {:id (keyword "board.wireframe.tag.state" "plugin")})

(defmethod editor-plugins/make-object-type-plugin :w-dropdown [_] dropdown-plugin)
(defmethod editor-plugins/make-object-type-plugin :w-group [_] group-plugin)
(defmethod editor-plugins/make-object-type-plugin :w-input [_] input-plugin)
(defmethod editor-plugins/make-object-type-plugin :w-slider [_] slider-plugin)
(defmethod editor-plugins/make-object-type-plugin :w-tag [_] tag-plugin)

(def ^:private label-font-size "Original: S$e (and cii)." {:xs 11 :s 13 :m 15 :l0 15 :l1 18 :l2 21})
(def ^:private label-line-height "Original: T$e (and dii)." {:xs 12 :s 16 :m 20 :l0 20 :l1 24 :l2 28})

(def ^:private group-padding
  "The padding of a group's option text by size. Original: hii."
  {:xs {:left 18 :top 2 :right 4 :bottom 2} :s {:left 20 :top 2 :right 4 :bottom 2}
   :m {:left 24 :top 4 :right 4 :bottom 4} :l0 {:left 31 :top 6 :right 4 :bottom 6}
   :l1 {:left 36 :top 8 :right 4 :bottom 8} :l2 {:left 42 :top 10 :right 4 :bottom 10}})

(defn- px [n] (str n "px"))

(defn- padding
  "CSS for a padding map: top right bottom left."
  [{:keys [top right bottom left]}]
  (str/join " " (map px [top right bottom left])))

(defn- theme-of [object]
  (flow/sub @flow/app-db :theme.state/theme (:parent-id object)))

(defn- css-color [object tok]
  (second (kit/color-of (theme-of object) tok :default)))

(defn- text-empty? [block] (str/blank? (layout/block-text block)))

(defn- title-css
  "A label: bold, in the label colour, with some room at its sides while it is
  empty. Original: X$e."
  [object block]
  (let [size (kit/size object)]
    {:font-weight 700 :white-space "pre"
     :font-size (px (label-font-size size)) :line-height (px (label-line-height size))
     :padding (if (text-empty? block) "0px 3px 0px 3px" "0px")
     :color (css-color object :wf-label)}))

(defn- title? [block] (= :title (:tag block)))

(defn- blocks-of [object] (input/sorted-blocks object))

(defn- index-of [blocks id] (input/block-index blocks id))

(defmethod plugin-views/block-css (:id slider-plugin) [_ object _id block]
  (when (title? block) (title-css object block)))

(defn- field-pads
  "The padding of an input's text by its size, the icon's side taking the icon
  and the space after it. Original: Ryf."
  [object]
  (let [[across down] (kit/by-size objects/field-padding object)
        icon (kit/icon-of object objects/input-icon-margin)
        pads {:top down :right across :bottom down :left across}]
    (if icon
      (update pads (:placement icon) + (:size icon) (:margin icon))
      pads)))

(defmethod plugin-views/block-css (:id input-plugin) [_ object id block]
  (if (title? block)
    (title-css object block)
    ;; A text area's blocks sit one under the other: the padding is the box's
    ;; around all of them. Original: Yyf.
    (let [blocks (blocks-of object)
          i (index-of blocks id)
          first-body? (or (zero? i) (and (= 1 i) (not= :p (:tag (second (first blocks))))))
          last? (= i (dec (count blocks)))]
      {:white-space "pre-wrap"
       :padding (padding (cond-> (field-pads object)
                           (not first-body?) (assoc :top 0)
                           (not last?) (assoc :bottom 0)))
       :color (second (objects/text-color (theme-of object) object))})))

(defmethod plugin-views/block-css (:id dropdown-plugin) [_ object id block]
  (if (title? block)
    (title-css object block)
    ;; An option's box: the padding of a field, the first option with the room of the
    ;; chevron on its right, the second set apart from it. Original: kzf with jzf.
    (let [[across down] (kit/by-size objects/field-padding object)
          i (index-of (filterv (comp #{:p} :tag val) (blocks-of object)) id)
          pads {:top down :right across :bottom down :left across}]
      (cond-> {:white-space "pre-wrap" :line-height (px (kit/line-height object))
               :padding (padding (cond-> pads (zero? i) (update :right + (kit/by-size objects/chevron-room object))))
               :color (css-color object (if (= :disabled (get-in object [:data :state])) :wf-disabled-text :wf-text))}
        (= 1 i) (assoc :margin-top (px objects/option-gap))))))

(defmethod plugin-views/block-css (:id group-plugin) [_ object _id block]
  (if (title? block)
    (title-css object block)
    {:line-height (px (kit/line-height object)) :padding (padding (kit/by-size group-padding object))
     :color (css-color object (if (= :disabled (get-in object [:data :state])) :wf-disabled-text :wf-text))}))
