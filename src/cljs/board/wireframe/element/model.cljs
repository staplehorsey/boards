(ns board.wireframe.element.model
  "The wireframe components: the list the Components tool offers, and the
  sizes of the ones that can be placed. Original: the element catalog $Se
  (main.js:465895), its order in the picker and H2h."
  (:require [clojure.string :as str]))

(def elements
  "Every component in the picker's order: id, name, icon and the key that
  picks it from the keyboard in the wireframe mode. Original: $Se with
  CXm."
  [{:id :rect :name "Rectangle" :icon :obj-rectangle-fill-20 :shortcut "r"}
   {:id :button :name "Button" :icon :obj-button-fill-20 :shortcut "b"}
   {:id :link :name "Link" :icon :link-text-two-tone-20}
   {:id :divider :name "Line" :icon :divider-solid-20 :shortcut "l"}
   {:id :annotation :name "Annotation" :icon :obj-annotation-20 :shortcut "a"}
   {:id :image :name "Image" :icon :image-outline-20 :shortcut "g"}
   {:id :input :name "Text input" :icon :obj-text-input-short-20 :shortcut "p"}
   {:id :avatar :name "Avatar" :icon :avatar-outline-20 :shortcut "v"}
   {:id :ellipse :name "Circle" :icon :obj-circle-outline-20 :shortcut "o"}
   {:id :checkbox :name "Checkbox" :icon :check-square-outline-20}
   {:id :radio-button :name "Radio button" :icon :obj-radio-button-20}
   {:id :dropdown :name "Dropdown" :icon :obj-dropdown-outline-20}
   {:id :h-tabs :name "Tabs" :icon :obj-tabs-horz-20}
   {:id :h-mobile-tabs :name "Tabs, mobile" :icon :obj-tabs-mobile-20}
   {:id :v-tabs :name "Tabs, vertical" :icon :obj-tabs-vert-20}
   {:id :textarea :name "Textarea" :icon :obj-text-input-long-20}
   {:id :lorem-ipsum :name "Text, lorem" :icon :obj-text-lorem-20}
   {:id :block-font :name "Text, block" :icon :obj-text-block-20}
   {:id :slider :name "Slider" :icon :obj-slider-20}
   {:id :progress-bar :name "Progress bar" :icon :obj-progress-bar-20}
   {:id :overlay :name "Overlay" :icon :obj-overlay-20}
   {:id :table :name "Table" :icon :obj-table-20}
   {:id :toggle :name "Switch" :icon :obj-toggle-20}
   {:id :tooltip :name "Tooltip" :icon :obj-tooltip-20}
   {:id :stars :name "Stars" :icon :obj-stars-20}
   {:id :video :name "Video" :icon :obj-video-20}
   {:id :map :name "Map" :icon :obj-map-20}
   {:id :tag :name "Tag" :icon :obj-tag-20}])

(def by-id (into {} (map (juxt :id identity)) elements))

(def by-shortcut (into {} (keep (fn [e] (when-let [s (:shortcut e)] [s e]))) elements))

(def placeable
  "The components that can be placed, with the object type each makes."
  {:rect :w-shape :ellipse :w-shape :image :w-shape :avatar :w-shape :video :w-shape
   :button :w-button :link :w-button :tag :w-tag
   :input :w-input :textarea :w-input :dropdown :w-dropdown
   :checkbox :w-group :radio-button :w-group
   :h-tabs :w-tabs :h-mobile-tabs :w-tabs :v-tabs :w-tabs :tooltip :w-tooltip :toggle :w-toggle
   :slider :w-slider :progress-bar :w-slider :stars :w-slider
   :divider :w-divider :annotation :w-annotation
   :lorem-ipsum :w-lorem :block-font :w-lorem :overlay :w-overlay :map :w-pattern :table :fresh-table})

(def ^:private keywords
  "The words that find components, in order, each with the components it
  stands for. Original: i2f (main.js:465897)."
  [["table" [:table]] ["map" [:map]] ["bar" [:progress-bar]] ["ring" [:ellipse]] ["progress" [:progress-bar]]
   ["radiobutton" [:radio-button]] ["review" [:stars]] ["shape" [:rect :ellipse]] ["grid" [:table]]
   ["area" [:textarea]] ["image" [:image]] ["tooltip" [:tooltip]] ["spreadsheet" [:table]]
   ["placeholder" [:lorem-ipsum :block-font]] ["divider" [:divider]]
   ["forms" [:input :button :dropdown :checkbox :radio-button :toggle :textarea :slider :stars]]
   ["component" (mapv :id elements)] ["vertical" [:v-tabs]] ["video" [:video]] ["dropdown" [:dropdown]]
   ["checkbox" [:checkbox :toggle]] ["modal" [:overlay]] ["oval" [:ellipse]] ["block" [:block-font]]
   ["outline" [:button]] ["loading" [:progress-bar]] ["slider" [:slider]] ["sheet" [:table]]
   ["avatar" [:avatar]] ["section" [:rect]] ["ellipse" [:ellipse]] ["tag" [:tag]]
   ["tabs" [:h-mobile-tabs :h-tabs :v-tabs]] ["switch" [:toggle :checkbox]] ["stars" [:stars]]
   ["solid" [:button]] ["text" [:textarea :input :link :lorem-ipsum :block-font]]
   ["input" [:input :dropdown :checkbox :radio-button :toggle :textarea :slider :stars]]
   ["line" [:divider]] ["textarea" [:textarea]] ["link" [:link]] ["square" [:rect]]
   ["toggle" [:toggle :checkbox]] ["horizontal" [:h-mobile-tabs :h-tabs]] ["annotation" [:annotation]]
   ["mobile" [:h-mobile-tabs]] ["ipsum" [:lorem-ipsum :block-font]] ["lorem" [:lorem-ipsum :block-font]]
   ["rating" [:stars]] ["options" [:checkbox :radio-button :dropdown :toggle]] ["circle" [:ellipse]]
   ["rectangle" [:rect]] ["data" [:table]] ["overlay" [:overlay]]
   ["button" [:button :link :checkbox :radio-button :toggle]] ["pill" [:rect :tag]] ["badge" [:tag]]])

(defn- word-matches
  "For a word, each component its keywords (those it starts) stand for, with
  the component's place in the first such keyword's list and the keyword's
  place among those. Original: j2f."
  [word]
  (let [hits (filter (fn [[k _]] (str/starts-with? k word)) keywords)]
    (reduce (fn [m [rank [_ ids]]]
              (reduce (fn [m [pos id]] (if (m id) m (assoc m id [pos rank])))
                      m (map-indexed vector ids)))
            {} (map-indexed vector hits))))

(defn search
  "The components a search finds, best first: those every word finds, by the
  average place they have in the lists of their keywords. Original: l2f."
  [query]
  (let [words (remove str/blank? (str/split (str/lower-case (or query "")) #"\s+"))]
    (if (empty? words)
      elements
      (let [per-word (mapv word-matches words)
            scored (for [{:keys [id] :as e} elements
                         :let [hits (keep #(% id) per-word)]
                         :when (= (count hits) (count per-word))]
                     [[(/ (reduce + (map first hits)) (count hits)) (apply min (map second hits))] e])]
        (mapv second (sort-by first scored))))))

(defn matches?
  "Whether a search finds a component."
  [{:keys [id]} query]
  (boolean (some #(= id (:id %)) (search query))))

(defn tags
  "The words that find component `id` in the add menu: the keywords that
  stand for it. Original: i2f, read the other way."
  [id]
  (vec (keep (fn [[word ids]] (when (and (some #{id} ids) (not= "component" word)) word)) keywords)))
