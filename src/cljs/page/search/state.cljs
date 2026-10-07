(ns page.search.state
  "Searching in a doc (the popup opened by \"Search in this doc…\"): the places
  its text has the words typed, in the order of the doc, the one the search
  stands at, and the toggle lists a match is in that are opened for it (only
  on this screen: the doc keeps them collapsed). Original: page.search.state
  (text-ranges, local-expansion-choices) and page.search.plugin."
  (:require [board.text.layout :as layout]
            [clojure.string :as str]
            [editor.selection.range :as range]
            [page.state :as page]
            [uni.flow :as flow]))

(def ^:private max-matches 500)

(defn matches
  "The places of the doc `o` (as the editor takes it) with `text`:
  [{:block-id :start :end}] in the order of the doc."
  [o text]
  (let [q (str/lower-case (str/trim (or text "")))]
    (if (str/blank? q)
      []
      (vec (take max-matches
                 (for [[id block] (sort-by (comp str :idx val) (get-in o [:data :content]))
                       [start end] (range/occurrences (layout/block-text block) q)]
                   {:block-id id :start start :end end}))))))

(flow/reg-sub ::matches (fn [db doc-id text] (matches (page/editable db doc-id) text)))

(flow/reg-sub ::current (fn [db] (::current db 0)))

(flow/reg-sub ::expanded (fn [db] (::expanded db #{})))

(defn- hidden-in
  "The collapsed toggles of `blocks` ([[id block] …] in order) that block
  `block-id` is inside, which are not open yet."
  [blocks expanded block-id]
  (loop [bs blocks stack []]
    (when-let [[id b] (first bs)]
      (let [level (:indent b 0)
            stack (filterv #(< (:level %) level) stack)]
        (if (= id block-id)
          (->> stack (filter #(and (:collapsed? %) (not (expanded (:id %))))) (mapv :id))
          (recur (next bs)
                 (cond-> stack (= :togglelist (:tag b)) (conj {:id id :level level :collapsed? (:collapsed? b)}))))))))

(defn reveal
  "Opens the collapsed toggles block `block-id` of doc `doc-id` is inside."
  [db doc-id block-id]
  (let [blocks (sort-by (comp str :idx val) (get-in (page/editable db doc-id) [:data :content]))
        open (hidden-in blocks (::expanded db #{}) block-id)]
    (cond-> db (seq open) (update ::expanded (fnil into #{}) open))))

(defn go-to
  "The search stands at match `i` of `matches`, opening what hides it."
  [db doc-id matches i]
  (let [n (count matches)]
    (if (pos? n)
      (let [i (mod i n)]
        (-> (assoc db ::current i)
            (reveal doc-id (:block-id (nth matches i)))))
      db)))

(defn step
  "Moves the search `delta` matches (1 next, -1 previous) in doc `doc-id` for `text`."
  [db doc-id text delta]
  (go-to db doc-id (matches (page/editable db doc-id) text) (+ (::current db 0) delta)))

(flow/reg-event ::step step)

(defn set-current
  "The search stands at match `i`."
  [db doc-id text i]
  (go-to db doc-id (matches (page/editable db doc-id) text) i))

(flow/reg-event ::set-current set-current)

(defn reset
  "A new search: it starts at the first match and nothing is open."
  [db]
  (dissoc db ::current ::expanded))

(flow/reg-event ::reset reset)

(defn toggled
  "Toggle `block-id` was clicked while a search had it open: it goes back to
  what the doc says (that it is collapsed, then it is closed by this)."
  [db block-id]
  (update db ::expanded (fnil disj #{}) block-id))
