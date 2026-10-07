(ns editor.toggle.state
  "Collapsing the toggle list items of a doc. A click on a toggle's arrow flips
  it; with alt it sets the toggles beside it (those of its level under the same
  parent) as it goes, with shift the toggles inside it, with both the toggles
  inside those beside it too. Original: editor.toggle.state (toggle-block-id,
  toggle-peers, toggle-recursively, toggle-peers-recursively, track)."
  (:require [editor.core.views.input :as input]
            [page.search.state :as search]
            [page.state :as page]
            [uni.flow :as flow]))

(defn track
  "The toggle is tracked as a user event. Original: track (no server here)."
  [db & _]
  db)

(flow/reg-event ::track track)

(defn toggle-block-id
  "Collapses or expands toggle block `block-id` of doc `page-id`. Original:
  toggle-block-id."
  [db page-id block-id]
  (let [opened? (contains? (flow/sub db ::search/expanded) block-id)]
    (-> (if opened?
          ;; It shows open only for the search: the click closes it.
          (search/toggled db block-id)
          (input/toggle-collapsed db page-id block-id))
        (flow/call-event ::track :toggle-block))))

(flow/reg-event ::toggle-block-id toggle-block-id)

(defn- sorted [o] (vec (sort-by (comp str :idx val) (get-in o [:data :content]))))

(defn- run-end
  "The index after the blocks inside the one at `i` of `blocks` (deeper than it)."
  [blocks i]
  (let [level (:indent (val (nth blocks i)) 0)]
    (loop [j (inc i)]
      (if (and (< j (count blocks)) (> (:indent (val (nth blocks j)) 0) level)) (recur (inc j)) j))))

(defn- toggles-among
  "The ids of the toggle blocks of `blocks` from index `from` to `to` (excluded)."
  [blocks from to]
  (for [j (range from to) :let [[id b] (nth blocks j)] :when (= :togglelist (:tag b))] id))

(defn toggled-ids
  "The toggle blocks one click on block `block-id` sets: `peers?` the toggles
  beside it, `deep?` the toggles inside it (or inside each beside it)."
  [blocks block-id peers? deep?]
  (let [i (first (keep-indexed (fn [i [id _]] (when (= id block-id) i)) blocks))
        level (:indent (val (nth blocks i)) 0)
        ;; The blocks beside it: its level, until a block shallower than it.
        lo (loop [j i] (if (and (pos? j) (>= (:indent (val (nth blocks (dec j))) 0) level)) (recur (dec j)) j))
        hi (loop [j (inc i)] (if (and (< j (count blocks)) (>= (:indent (val (nth blocks j)) 0) level)) (recur (inc j)) j))
        own (fn [j] (if deep? (toggles-among blocks j (run-end blocks j)) (when (= :togglelist (:tag (val (nth blocks j)))) [(key (nth blocks j))])))]
    (vec (if peers?
           (mapcat own (filter #(= level (:indent (val (nth blocks %)) 0)) (range lo hi)))
           (own i)))))

(defn set-toggles
  "Collapses (or expands) the toggle blocks `ids` of doc `page-id`."
  [db page-id ids collapsed?]
  (if-let [o (some-> (page/editable db page-id) (assoc-in [:data :object-type] :page))]
    (let [o (reduce #(assoc-in %1 [:data :content %2 :collapsed?] collapsed?) o ids)]
      (page/save db (update o :data dissoc :object-type)))
    db))

(defn- toggle-many [db page-id block-id peers? deep?]
  (let [o (page/editable db page-id)
        blocks (sorted o)
        collapse? (not (get-in o [:data :content block-id :collapsed?]))]
    (-> (set-toggles db page-id (toggled-ids blocks block-id peers? deep?) collapse?)
        (flow/call-event ::track :toggle-block))))

(defn toggle-peers [db page-id block-id] (toggle-many db page-id block-id true false))
(defn toggle-recursively [db page-id block-id] (toggle-many db page-id block-id false true))
(defn toggle-peers-recursively [db page-id block-id] (toggle-many db page-id block-id true true))

(flow/reg-event ::toggle-peers toggle-peers)
(flow/reg-event ::toggle-recursively toggle-recursively)
(flow/reg-event ::toggle-peers-recursively toggle-peers-recursively)
