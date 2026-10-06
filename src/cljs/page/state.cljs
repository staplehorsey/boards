(ns page.state
  "A doc page's content: the blocks of its editor, kept in the file item
  (:data :content). The first block is the title, which is also the file's
  title, and an empty paragraph always ends the page. Original: the page
  editor's document (main.js n3) and its title plugin.
  TODO(port): the original keeps the document as items of their own: each
  block is a :block item under the page (its :tag, :idx and its text as a map
  of nodes, a character each, keyed by index) and the page's title is the
  file's :nodes; here the blocks are one :content map in the file item (and
  text is runs of strings), so a doc saved by the original is not read, nor
  does ours read as one."
  (:require [clojure.string :as str]
            [board.text.layout :as layout]
            [items.state :as items]
            [uni.core.str-index :as str-index]))

(defn- sorted [content] (sort-by (comp str :idx val) content))

(defn title-text
  "The text of the first block: the doc's title."
  [content]
  (some-> (first (sorted content)) val layout/block-text (str/replace #"\s*[\r\n]\s*" " ") str/trim))

(defn with-title-and-tail
  "Page file `item` with its first block a title, an empty paragraph at the
  end, and its :title the title block's text."
  [item]
  (let [content (get-in item [:data :content])
        blocks (vec (sorted content))
        [first-id first-block] (first blocks)
        content (cond-> content
                  (and first-block (not= :title (:tag first-block))) (assoc-in [first-id :tag] :title))
        [last-id last-block] (peek blocks)
        content (if (and last-block (not= last-id first-id) (seq (layout/block-text last-block)))
                  (assoc content (random-uuid) {:tag :p :idx (str-index/key-between (:idx last-block) nil) :content []})
                  content)]
    (-> item
        (assoc-in [:data :content] content)
        (assoc-in [:data :title] (or (title-text content) "")))))

(defn page? [item] (= :page (get-in item [:data :file-type])))

(defn save
  "Saves the edited page item (changes by the editor), marked for sync."
  [db item]
  (items/upsert-item-and-sync db (with-title-and-tail item)))
