(ns items.state.mention-suggestions
  "Who an @mention can name. Original: items.state.mention-suggestions
  (set-search-text, suggestions-request, clear-results, loaded?).
  The suggestions of an item (the one being written in: a comment's thread, an
  object, a doc page) are the workspace's people and teams that the text typed
  after the @ matches, from our server's `items.list-mention-suggestions`
  (the thread's people first, the user first when :self-first?). Each is
  {:kind :user :user-id :name :email} or {:kind :team :team-id :name
  :member-count}. A mention is saved as a [:ref {:user-id id}] (or
  {:team-id id}) element around the typed name, and the server tells the
  people it names (docs/SERVER.md, Notifications).
  Without a server the suggestions are empty, as the reference's are offline."
  (:require [app.api :as api]
            [board.comment.model :as model]
            [uni.flow :as flow]))

(def ^:private request-delay-ms "Original: the 100ms delay of the request (Cjd)." 100)

(flow/reg-sub ::root ::root)
(flow/reg-sub ::suggestions (fn [root item-id] (get-in root [item-id :suggestions])) [::root])
(flow/reg-sub ::loaded? (fn [root item-id] (boolean (get-in root [item-id :loaded?]))) [::root])
(flow/reg-sub ::search-text (fn [root item-id] (get-in root [item-id :search-text])) [::root])

(defn suggestions-request-success
  "The server's answer for `search-text`, kept unless the text moved on. Original: wjd."
  [db item-id search-text body]
  (if (= search-text (get-in db [::root item-id :search-text]))
    (update-in db [::root item-id] assoc :suggestions (mapv #(update % :kind keyword) (:suggestions body)) :loaded? true)
    db))

(flow/reg-event ::suggestions-request-success suggestions-request-success)

(defn suggestions-request-error
  "Original: xjd."
  [db item-id search-text]
  (if (= search-text (get-in db [::root item-id :search-text]))
    (update-in db [::root item-id] assoc :suggestions [] :loaded? true)
    db))

(flow/reg-event ::suggestions-request-error suggestions-request-error)

(defn suggestions-request
  "Asks for the people and teams `search-text` matches. Without a server the
  request fails, as the reference's does offline. Original: Ajd."
  [db item-id search-text & {:keys [self-first?]}]
  (if (api/server-mode?)
    (-> (api/call! "items.list-mention-suggestions"
                   (cond-> {:item-id item-id :search-text search-text :limit 20}
                     self-first? (assoc :self-first? true)))
        (.then #(flow/dispatch ::suggestions-request-success item-id search-text %))
        (.catch (fn [_] (flow/dispatch ::suggestions-request-error item-id search-text))))
    (js/setTimeout #(flow/dispatch ::suggestions-request-error item-id search-text)))
  db)

(flow/reg-event ::suggestions-request suggestions-request)

(defn set-search-text
  "The text typed after the @ in item `item-id` changed: its suggestions are
  asked for after 100ms (every change asks, the answers of older texts are
  dropped). Original: Cjd."
  [db item-id search-text & {:keys [self-first?]}]
  (js/setTimeout #(flow/dispatch ::suggestions-request item-id search-text :self-first? self-first?)
                 request-delay-ms)
  (update-in db [::root item-id] assoc :search-text search-text :loaded? false))

(flow/reg-event ::set-search-text set-search-text)

(defn clear-results
  "The mention menu closed. Original: Djd."
  [db item-id]
  (update db ::root dissoc item-id))

(flow/reg-event ::clear-results clear-results)

(def mention-node
  "The element a mention of a suggestion is. Original: the :ref mark of the search menu's pick."
  model/mention-node)
