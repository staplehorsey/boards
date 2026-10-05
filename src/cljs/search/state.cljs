(ns search.state
  "The text typed into a search field. Original: search.state (BAc, IAc,
  main.js:209700-209770, 441680-441705). The search itself, which asks the
  server's index (init-search, FAc), isn't ported: the local host answers
  none of it.

      {::root {:search-text string}}"
  (:require [uni.flow :as flow]))

(defn set-search-text
  "Original: BAc."
  [db text]
  (assoc-in db [::root :search-text] text))

(flow/reg-event ::set-search-text set-search-text)

(flow/reg-sub ::search-text #(get-in % [::root :search-text]))

(defn destroy-search
  "Forgets the search when its field goes away. Original: IAc (Czc)."
  [db]
  (dissoc db ::root))

(flow/reg-event ::destroy-search destroy-search)
