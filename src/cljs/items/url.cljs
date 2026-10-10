(ns items.url
  "Routes to items: /<title-words>-<short-id>."
  (:require [board.viewport.state :as viewport]
            [items.model :as model]
            [items.url.opts :as opts]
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

(defn short-id-from-slug
  "The short id a slug ends with (before the @ of a link to a block in it)."
  [slug]
  (last (clojure.string/split (first (clojure.string/split (or slug "") #"@")) #"-")))

(defn view-from-slug
  "The view rect of a link to a board position (the :vw option after the @), if any."
  [slug]
  (:vw (opts/decode (second (clojure.string/split (or slug "") #"@")))))

(defn presentation-from-slug
  "Whether a link opens the board presenting (the :p option after the @)."
  [slug]
  (boolean (:presentation? (opts/decode (second (clojure.string/split (or slug "") #"@"))))))

(defn anchor-from-slug
  "The block the slug's link is to (after its @), if any."
  [slug]
  (some-> (second (clojure.string/split (or slug "") #"@")) model/anchor-block-id))

;; Opening an item route selects the item whose short id ends the slug.
(defmethod router/go-route :items.routes/->item [db [_ {:keys [item-slug]}]]
  (let [short-id (short-id-from-slug item-slug)
        item (some #(when (= short-id (model/short-id (:item-id %))) %) (items.state/all-items db))]
    (if item
      ;; A link to a block in the item: the page scrolls to it once it shows
      ;; (page.views).
      (-> (assoc db ::anchor-block-id (anchor-from-slug item-slug))
          ;; A link to a board position: the board opens at that view (board.viewport.state).
          (viewport/set-linked-view (:item-id item) (view-from-slug item-slug))
          (flow/dispatch-next open-item-event (:item-id item))
          ;; A link that opens in presentation mode starts presenting once the board shows.
          (as-> db (if (presentation-from-slug item-slug)
                     (flow/dispatch-delayed db 800 (keyword "board.present.primary.state" "start-presenting") :no-fullscreen? true)
                     db)))
      db)))

(defmethod router/go-route :items.routes/->item-with-workspace-key [db [_ params query]]
  (router/go-route db [:items.routes/->item (select-keys params [:item-slug]) query]))

;; Back and Forward: the item the address names opens (its address is in the bar already).
(defonce ^:private history-listener
  (when (exists? js/window)
   (.addEventListener js/window "popstate"
                     (fn [_]
                       (when-let [route (router/url->route (str js/location.pathname js/location.search))]
                         (flow/dispatch :red.router/go route))))))

(flow/reg-sub ::anchor-block-id (fn [db _] (::anchor-block-id db)))

(flow/reg-event ::clear-anchor-block-id (fn [db] (dissoc db ::anchor-block-id)))
