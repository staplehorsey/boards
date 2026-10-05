(ns editor.link.search
  "Searching the boards and the texts on them for the link menu to link to.
  The original asks the server's index (search.state) and links to the item
  it finds; the local host answers none of that, so this searches the library
  in the app db: boards by title, and objects by their text (linking to the
  board they are on)."
  (:require [board.text.layout :as layout]
            [clojure.string :as str]
            [items.model :as model]
            [items.state :as items]
            [items.url :as url]
            [red.router :as router]))

(def ^:private max-results 10)

(defn- object-text [item]
  (str/join " " (keep (fn [b] (not-empty (layout/block-text b))) (vals (get-in item [:data :content])))))

(defn- board-url [board]
  (str (.. js/globalThis -location -origin) (router/path (url/labeled-route board {}))))

(defn search
  "The boards titled like `query` and the objects whose text has it, as
  [{:kind :board|:object :label :url :board-id}], boards first."
  [db query]
  (let [q (str/lower-case (str/trim (or query "")))]
    (if (empty? q)
      []
      (let [all (items/all-items db)
            boards (filter #(and (= :file (:item-type %)) (not (items/deleted? %))) all)
            by-id (into {} (map (juxt :item-id identity)) boards)
            match? #(str/includes? (str/lower-case (or % "")) q)]
        (->> (concat
              (for [b boards :let [title (get-in b [:data :title])] :when (match? title)]
                {:kind :board :label title :board-id (:item-id b) :url (board-url b)})
              (for [o all
                    :when (and (= :object (:item-type o)) (not (items/deleted? o)))
                    :let [board (by-id (:parent-id o)) text (object-text o)]
                    :when (and board (match? text))]
                {:kind :object :label (str/trim text) :board-id (:item-id board) :url (board-url board)}))
             (take max-results)
             vec)))))
