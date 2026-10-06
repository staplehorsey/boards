(ns search.state
  "Searching the workspace, and the text typed into a search field. Original:
  search.state (BAc, IAc, main.js:209700-209770, 441680-441705).
  The original's search is a request to a server index (items.search,
  init-search, FAc). Ours runs over the items in the app (editor.link.search,
  search.views): in server mode the app holds every item of the workspace,
  and locally the whole library, so no request is made; the remote path here
  fails and says so, as offline.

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
