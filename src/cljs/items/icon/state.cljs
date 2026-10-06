(ns items.icon.state
  "An item's chosen icon and its color. Original: ZSa and aTa (main.js:179336,
  179345), which the titlebar's icon picker (TBe) calls through the item
  update (yH): the icon is the item's `:data :icon-name`, its color `:data :color`."
  (:require [items.state :as items]
            [items.state.ops]
            [uni.flow :as flow]))

(def colors
  "The colors an item's icon takes. Original: $W.DIb."
  [:silver :blue :whimsy-blue :dark-purple :purple :green :dark-green :brown :pale-red :red :orange :yellow])

(defn default-color
  "The icon color an item has by default. Original: $Sa (items.icon.model)."
  [item]
  (case (:item-type item)
    :file (if (= :board (get-in item [:data :file-type])) :dark-purple :silver)
    :silver))

(defn item-color
  "Original: $W.Co."
  [item]
  (or (get-in item [:data :color]) (get-in item [:data :style :color]) (default-color item)))

(flow/reg-sub ::item-color (fn [item] (item-color item)) (fn [item-id] [:items.state/item item-id]))

(defn set-color
  "Original: aTa, through the item update (yH)."
  [item color] (assoc-in item [:data :color] color))

(defn set-icon-name
  "Original: ZSa."
  [item icon-name] (assoc-in item [:data :icon-name] icon-name))
