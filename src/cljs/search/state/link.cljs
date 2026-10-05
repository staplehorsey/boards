(ns search.state.link
  "The search behind the add link popup: typing searches the workspace after
  a pause, unless what is typed is an address. Original: search.state.link."
  (:require [board.link.object :as link]
            [clojure.string :as str]
            [search.state :as search]
            [uni.flow :as flow]))

(flow/reg-event ::begin-search (fn [db] (search/reset-search db)))

(defn search
  "Typing `text` into the popup. Original: search.state.link/search."
  [db text]
  (cond-> (search/reset-search db)
    (not (str/blank? text)) (flow/dispatch-debounced 250 :search.state/search (not (link/address? text)))))

(flow/reg-event ::search search)
