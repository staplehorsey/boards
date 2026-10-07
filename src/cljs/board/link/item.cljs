(ns board.link.item
  "A link to an item of the sidebar (a board, a folder), as dropping the item on a board makes it:
  where it goes (its address), what it says (its title, icon and color) and what kind of link it is
  (a board is a card with its thumbnail, a folder a line with its icon). Original: the methods of
  item-enrich-link-data (YZe) and ZZe."
  (:require [app.transit :as transit]
            [items.icon.state :as icon]
            [items.model :as model]
            [uni.core.str-index :as str-index]))

(defn- path-of [item] (str "/" (model/item-slug item)))

(defn- default-icon-name [item]
  (case (:item-type item)
    :file (if (= :board (get-in item [:data :file-type])) "wx-boards-board-v3" "file-text")
    :multipage "wx-boards-folder-tabbed"
    "wx-boards-folder"))

(defn- common [item link-type]
  {:url (path-of item) :link-type link-type :title (model/item-label item)
   :icon-name (or (get-in item [:data :icon-name]) (default-icon-name item))
   :color (icon/item-color item)})

(defn link-data
  "What a link to `item` says: {:url :link-type :title :icon-name :color} and for a board its
  :thumbnail-url and :link-meta; nil for an item that has no link of its own. Original: YZe."
  [item]
  (case (:item-type item)
    :file (let [data (common item :boards)]
            (assoc data :thumbnail-url (str (:url data) "/thumbnail")
                   :link-meta {:file-type (get-in item [:data :file-type])}))
    (:folder :multipage) (common item :boards-folder)
    nil))

(defn object-data
  "The data of the link object for `item` (without its place), nil when it has no link of its own.
  Original: ZZe."
  [item]
  (when-let [{:keys [title] :as link} (link-data item)]
    (cond-> (merge {:object-type :link :v 91 :enrich-title title
                    :content {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content (if (seq title) [title] [""])}}}
                   (dissoc link :title))
      (nil? (:link-meta link)) (dissoc :link-meta))))

(defn object
  "The link object for `item` on board `file-id`, its corner at `pos`, nil when it has no link of its own."
  [item file-id pos]
  (when-let [data (object-data item)]
    {:item-id (random-uuid) :parent-id file-id :item-type :object :created (transit/now)
     :data (assoc data :rect {:x (:x pos) :y (:y pos) :width 302 :height 204})}))
