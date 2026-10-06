(ns items.state.errors
  "Items that couldn't be opened, and why: the pane that shows one draws the
  error's page instead (items.views.content/error*). Original: the item
  loading errors (items.state.errors/item-loading-error), which the original's
  pane shows through jBi: :forbidden (the request access page),
  :password-required (the password page) and :not-found.
  An item the user can't open has no item in the store, so its error is kept
  under its id: {:error :forbidden|:password-required|:not-found
  :details {...}}."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::item-loading-error (fn [db item-id] (get-in db [::errors item-id])))

(defn set-item-error
  "Records that item `item-id` can't be opened, with `error` and `details`
  the error's page reads (the share link's token for :password-required)."
  [db item-id error & [details]]
  (assoc-in db [::errors item-id] {:error error :details details}))

(flow/reg-event ::set-item-error set-item-error)

(defn clear-item-error [db item-id]
  (update db ::errors dissoc item-id))

(flow/reg-event ::clear-item-error clear-item-error)
