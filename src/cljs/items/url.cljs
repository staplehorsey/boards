(ns items.url
  "Routes to items: /<title-words>-<short-id>."
  (:require [items.model :as model]
            [items.state]
            [red.router :as router]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn labeled-route
  "The route for `item`, including its title words in the slug."
  [item {:keys [workspace-key]}]
  (when item
    (let [slug (model/item-slug item)]
      (if workspace-key
        [:items.routes/->item-with-workspace-key {:workspace-key workspace-key :item-slug slug}]
        [:items.routes/->item {:item-slug slug}]))))

(flow/reg-sub ::labeled-route (fn [workspace-key item & _] (labeled-route item {:workspace-key workspace-key}))
              [:workspace.state.get/active-workspace-key])
(flow/reg-sub ::labeled-url
              (fn [route _] (when route (str js/window.location.origin (router/path route))))
              (fn [item] [::labeled-route item]))
(flow/reg-sub ::best-route (fn [[workspace-key item] _] (labeled-route item {:workspace-key workspace-key}))
              (fn [item-id] [[:workspace.state.get/active-workspace-key] [:items.state/item item-id]]))

(def ^:private open-item-event
  "Registered by app.boot, which requires this namespace."
  (keyword "app.boot" "open-item"))

(defn short-id-from-slug [slug] (last (clojure.string/split (or slug "") #"-")))

;; Opening an item route selects the item whose short id ends the slug.
(defmethod router/go-route :items.routes/->item [db [_ {:keys [item-slug]}]]
  (let [short-id (short-id-from-slug item-slug)
        item (some #(when (= short-id (model/short-id (:item-id %))) %) (items.state/all-items db))]
    (if item (flow/dispatch-next db open-item-event (:item-id item)) db)))
