(ns search.state
  "Searching the workspace. Original: search.state.
  TODO(server): the search is a request to the server (items.search); with no
  server it always fails, and says so."
  (:require [uni.flow :as flow]))

(def failed-message "Search failed. Please try again.")

(flow/reg-sub ::error (fn [db] (get db ::error)))

(defn reset-search
  "Forgets the last search and its failure."
  [db]
  (dissoc db ::error))

(defn search-workspace-remote-error
  "The search request failed. Original: search-workspace-remote-error."
  [db]
  (assoc db ::error failed-message))

(flow/reg-event ::search-workspace-remote-error search-workspace-remote-error)

(defn search
  "Runs the search; `remote?` asks the server, which isn't there."
  [db remote?]
  (cond-> (reset-search db)
    remote? (flow/dispatch-next ::search-workspace-remote-error)))

(flow/reg-event ::search search)
