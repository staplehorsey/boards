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
  "The icon color an item has by default. Original: $Sa (items.icon.model), a file's
  from its file type's meta (Sqj: a board's dark purple, a doc's blue)."
  [item]
  (case (:item-type item)
    :file (case (get-in item [:data :file-type]) :board :dark-purple :page :blue :silver)
    :silver))

(defn default-icon-name
  "The icon an item shows while it has none of its own. Original: YSa
  (items.icon.model/default-icon-name), a file's from its file type's meta
  (:icon-name: a board's wx-boards-board-v3, a doc's wx-boards-doc-v3). The wx-*
  names are the original's app artwork, which the icon index maps to Lucide icons
  (tools/icons/original-names.json)."
  [item]
  (case (:item-type item)
    :file (case (get-in item [:data :file-type]) :board "wx-boards-board-v3" :page "wx-boards-doc-v3" "file-text")
    :section "lock"
    :trash "wx-trash"
    :multipage "wx-boards-folder-tabbed"
    :folder "wx-boards-folder"
    :task "todo"
    nil))

(defn icon-name
  "The icon an item shows: its own, else its type's. Original: $W.Ao."
  [item]
  (or (get-in item [:data :icon-name]) (default-icon-name item)))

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
