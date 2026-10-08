(ns board.clipboard.apps.objects
  "The objects the converters of other apps' clipboards make that need what the editor adds to the board
  (apart from board.clipboard.apps.build, which is made of what needs none of it)."
  (:require [board.mindmap.state :as mindmap]
            [board.movable.state.add :as movable-add]
            [clojure.string :as str]
            [uni.core.str-index :as str-index]))

(defn code-object
  "A code object of board `file-id` for the lines of `text`, in `syntax`, with line numbers. Original: tEf
  (R0d with :code, v1f)."
  [db file-id text syntax]
  (-> (movable-add/new-unstyled-object db {:type :code} file-id)
      (assoc-in [:data :content]
                (second (reduce (fn [[prev out] line]
                                  (let [k (str-index/key-between prev nil)]
                                    [k (assoc out (random-uuid) {:tag :code-block :idx k :syntax syntax :content (if (seq line) [line] [])})]))
                                [nil {}] (str/split text #"\n" -1))))
      (assoc-in [:data :line-numbers?] true)))

(defn mindmap-object
  "A mind map node of the level (and side of its root) `info` says. Original: vEf."
  [db file-id {:keys [level side]}]
  (-> (movable-add/new-unstyled-object db {:type :mindmap} file-id)
      (update :data merge {:content (movable-add/block) :level level :is-root? (zero? level)
                           :inherited-style {:layout :horizontal :lines :curvy :deco :outline}})
      (update :data dissoc :url)
      (cond-> side (assoc-in [:data :inherited-style :side] side))))

(defn inherit-mindmap-styles
  "`objects` with the mind map nodes in them having the style the nodes above them pass down, from the
  roots down. Original: what a pasted mind map's nodes are given when they are added."
  [objects]
  (let [mind? #(= :mindmap (get-in % [:data :object-type]))
        by-id (volatile! (into {} (map (juxt :item-id identity)) objects))
        done (volatile! #{})
        settle (fn settle [o]
                 (let [id (:item-id o)]
                   (if (or (contains? @done id) (not (mind? o)) (zero? (get-in o [:data :level] 0)))
                     (get @by-id id)
                     (let [parent (some-> (get-in o [:data :parent-object-id]) (@by-id) settle)
                           o' (if (and parent (mind? parent)) (mindmap/inherit-from parent (get @by-id id)) (get @by-id id))]
                       (vswap! by-id assoc id o')
                       (vswap! done conj id)
                       o'))))]
    (mapv settle objects)))
