(ns template.browser.model
  "What the template browser lists for a query. Original: template.browser.state
  (S6d results, m6d query, t6d searching?), lOc (the search) and Z5d (the
  suggestions, in groups).
  A query is {:type … :query \"text\"}: :suggested, :workspace (the user's own
  library: \"My boards\"), :all, :search, or a category (:popular, :diagrams …)."
  (:require [clojure.string :as str]
            [items.model :as model]))

(def categories
  "The categories of the standard templates, in the order the browser lists them
  (the original's bej). A template belongs to those of its :tags."
  [[:popular "Popular"] [:diagrams "Diagrams"] [:product-docs "Product docs"]
   [:project-management "Project management"] [:whiteboarding "Whiteboarding"] [:wireframes "Wireframes"]
   ;; More the built-in set (template.builtin) is sorted into: the original's older categories and uses.
   [:getting-started "Getting started"] [:brainstorming "Brainstorming"] [:retrospective "Retrospectives"]
   [:planning "Planning"] [:strategy "Strategy"] [:research "Research"] [:team-building "Team building"]
   [:meetings "Meetings"]])

(def suggestion-limit
  "How many templates the suggested view lists at most (eK of Z5d)."
  24)

(defn- label [template] (str (model/item-label template)))

(defn by-name
  "`templates` sorted by name."
  [templates]
  (sort-by (comp str/lower-case label) templates))

(defn- newest-first [templates]
  (sort-by #(some-> (:created %) .getTime) > templates))

(defn suggestions
  "The suggested templates from the `available` ones, in groups of at most their
  size and `suggestion-limit` in all, none twice: the ones last used
  (`recent-ids`, up to 6), the newest of the user's (3) and a few more of them
  (6, at random, `shuffle`). Original: Z5d with O6d, P6d and R6d (the standard
  library's groups have no templates here)."
  [available recent-ids shuffle & [builtin]]
  (let [by-id (into {} (map (juxt :item-id identity)) (concat available builtin))
        groups [{:limit 6 :templates (keep by-id recent-ids)}
                {:limit 3 :templates (newest-first available)}
                ;; The built-in set stands for the standard library's random group (8).
                {:limit 8 :templates (shuffle builtin)}
                {:limit 6 :templates (shuffle available)}]]
    (loop [groups groups taken [] left suggestion-limit]
      (if (or (zero? left) (empty? groups))
        taken
        (let [{:keys [limit templates]} (first groups)
              taken-ids (into #{} (map :item-id) taken)
              added (->> templates (remove #(taken-ids (:item-id %))) (take (min left limit)) vec)]
          (recur (rest groups) (into taken added) (- left (count added))))))))

(defn- words [s] (remove str/blank? (str/split (str/lower-case (str s)) #"\s+")))

(defn- score
  "How well `template` matches the words of `query`: each word counts for its
  occurrence in the name (twice) and in the description. Nothing, if a word is
  in neither. Original: lOc's ranking."
  [query template]
  (let [name* (str/lower-case (label template))
        description (str/lower-case (str (get-in template [:data :description])))
        scores (map (fn [w] (+ (if (str/includes? name* w) 2 0) (if (str/includes? description w) 1.5 0))) (words query))]
    (when (and (seq scores) (every? pos? scores)) (reduce + scores))))

(defn search
  "The `templates` that match `query`, the best match first."
  [templates query]
  (->> templates
       (keep (fn [t] (when-let [s (score query t)] [s t])))
       (sort-by (comp - first))
       (mapv second)))

(defn in-category? [category template]
  (boolean (some #{category} (get-in template [:data :tags]))))

(defn results
  "The templates `available` lists for `query`. Original: S6d."
  [{:keys [type query] :as _query} available recent-ids shuffle & [builtin]]
  (let [everything (concat available builtin)]
    (case type
      :suggested (suggestions available recent-ids shuffle builtin)
      :workspace (by-name available)
      :search (search (by-name everything) query)
      :all (by-name everything)
      (filterv #(in-category? type %) (by-name everything)))))

(defn searching?
  "Whether `query` is a search for some text. Original: t6d."
  [{:keys [type query]}]
  (and (= :search type) (not (str/blank? query))))

(defn heading
  "The title over the results of `query`. `workspace-name` is the user's library's."
  [{:keys [type query]} workspace-name]
  (case type
    :suggested "Suggested templates"
    :workspace workspace-name
    :search (str "Results for “" query "”")
    :all "All templates"
    (str (some (fn [[k n]] (when (= k type) n)) categories) " templates")))
