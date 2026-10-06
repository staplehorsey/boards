(ns items.state.pinlist
  "Favorites: the user's pinlist of the workspace, an ordered list of items.
  Original: items.state.pinlist (add-favorite, remove-favorite,
  item-in-favorites?, ordered-item-ids, reorder-item; main.js:440656-440702
  with the pinlist item DOb names).
  The original keeps the favorites in a :pinlist item of the workspace; with
  this server each user's list is its own (docs/SERVER.md, `favorites.*`),
  read when the workspace opens, kept in step with the server's answers, and
  re-read when another browser changes it (the account event `favorites`).
  The local library has no account, so no favorites; the original too shows
  none to a signed-out user."
  (:require [app.api :as api]
            [app.snackbar.state]
            [items.state :as items]
            [items.trash.state]
            [uni.flow :as flow]
            [workspace.state.get]))

(def title
  "The pinlist's name. Original: LOb (\"Favorites\" in en-US)."
  "Favorites")

(defn- active-workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

(defn- ids-of [body] (mapv :item-id (:items body)))

(flow/reg-sub ::favorites-loaded?
              (fn [db] (contains? (::favorites db) (active-workspace-id db))))

;; The favorite items' ids of the open workspace, in order. Original: iQm (ordered-item-ids).
(flow/reg-sub ::ordered-item-ids
              (fn [db] (get-in db [::favorites (active-workspace-id db)] [])))

;; Whether favorites exist for this user here: a signed-in user of a server.
;; Original: the pinlist's id (tPb) being present.
(flow/reg-sub ::available?
              (fn [db] (boolean (and (api/server-mode?) (:logged-in? db) (contains? (::favorites db) (active-workspace-id db))))))

;; Original: Atl (item-in-favorites?).
(flow/reg-sub ::item-in-favorites?
              (fn [ids item-id] (boolean (some #{item-id} ids)))
              [::ordered-item-ids])

(flow/reg-sub ::items
              ;; The favorite items that are loaded and not removed, in order.
              (fn [db]
                (->> (get-in db [::favorites (active-workspace-id db)])
                     (keep #(items/get-item db %))
                     (remove #(or (items/deleted? %) (items/removed? %)))
                     vec)))

(defn set-favorites
  "Records the favorites (`ids`, in order) of `workspace-id`."
  [db workspace-id ids]
  (assoc-in db [::favorites workspace-id] (vec ids)))

(flow/reg-event ::set-favorites set-favorites)

(defn load-favorites
  "Reads the user's favorites of the open workspace from the server."
  [db]
  (let [w (active-workspace-id db)]
    (when (and w (api/server-mode?) (:logged-in? db) (not (flow/sub db :workspace.state.get/guest?)))
      (-> (api/call! "favorites.list" {:workspace-id w})
          (.then #(flow/dispatch ::set-favorites w (ids-of %)))
          (.catch (fn [_] nil))))
    db))

(flow/reg-event ::load-favorites load-favorites)

(defn- call!
  "Calls favorites action `action`; the server's answer is the list as it is,
  which replaces the optimistic one (a failure reads it again)."
  [w action params]
  (-> (api/call! action (assoc params :workspace-id w))
      (.then #(flow/dispatch ::set-favorites w (ids-of %)))
      (.catch (fn [_] (flow/dispatch ::load-favorites)))))

(defn- snackbar! [text]
  (flow/dispatch :app.snackbar.state/show-snackbar
                 {:icon :check-square-outline-20 :icon-color "oklch(73% 0.108778 184)" :title text}))

(defn add-favorite
  "Puts `item-id` among the favorites, last. Original: Elk with uwc."
  [db item-id]
  (let [w (active-workspace-id db)]
    (if (and w (api/server-mode?))
      (do (call! w "favorites.add" {:item-id item-id})
          (update-in db [::favorites w] #(if (some #{item-id} %) (vec %) (conj (vec %) item-id))))
      db)))

(flow/reg-event ::add-favorite add-favorite)

(defn remove-favorite
  "Takes `item-id` out of the favorites. Original: JAk with vwc."
  [db item-id]
  (let [w (active-workspace-id db)]
    (if (and w (api/server-mode?))
      (do (call! w "favorites.remove" {:item-id item-id})
          (update-in db [::favorites w] #(vec (remove #{item-id} %))))
      db)))

(flow/reg-event ::remove-favorite remove-favorite)

(defn reorder-item
  "Moves favorite `item-id` before `before-id`, or to the end. Original: atm (eDe)."
  [db item-id before-id]
  (let [w (active-workspace-id db)]
    (if (and w (api/server-mode?))
      (do (call! w "favorites.reorder" (cond-> {:item-id item-id} before-id (assoc :before-id before-id)))
          (update-in db [::favorites w]
                     (fn [ids]
                       (let [ids (vec (remove #{item-id} ids))
                             at (or (some (fn [[i id]] (when (= id before-id) i)) (map-indexed vector ids)) (count ids))]
                         (into (subvec ids 0 at) (cons item-id (subvec ids at)))))))
      db)))

(flow/reg-event ::reorder-item reorder-item)

(defn toggle-favorite
  "Adds or removes `item-id`, and says so (the actions menu's entry and the
  star). Original: chi, wgi."
  [db item-id]
  (if (flow/sub db ::item-in-favorites? item-id)
    (do (snackbar! (str "Removed from " title)) (remove-favorite db item-id))
    (do (snackbar! (str "Added to " title)) (add-favorite db item-id))))

(flow/reg-event ::toggle-favorite toggle-favorite)

(defn can-favorite?
  "Whether the star and menu entry are offered for `item`: favorites exist, and
  the item is in this workspace and not in the Trash. Original: the star's
  condition in xgi (logged in, not removed)."
  [db item]
  (boolean (and item
                (flow/sub db ::available?)
                (not (items/removed? item))
                (not (flow/sub db :items.trash.state/item-or-parent-removed? (:item-id item)))
                (#{:file :folder :multipage :section} (:item-type item)))))

(flow/reg-sub ::can-favorite?
              (fn [db item-id] (can-favorite? db (items/get-item db item-id))))
