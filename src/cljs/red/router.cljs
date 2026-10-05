(ns red.router
  "Routes as data, [route-name path-params query-params], and navigation.

  TODO(port): the original builds a reitit router from the full route table
  (main.js:453221, items/team/settings/… routes with path regexes) and matches
  URLs back to routes on navigation. This port covers the item routes the
  local app uses; replace with the reitit table when routing is ported."
  (:require [clojure.string :as str]
            [uni.flow :as flow]))

(def ^:private templates
  {:items.routes/->new-item "/new"
   :items.routes/->recent "/recent"
   :items.routes/->item "/:item-slug"
   :items.routes/->item-with-workspace-key "/:workspace-key/:item-slug"
   :items.routes/->workspace-home "/:workspace-key"})

(defn path
  "The URL path (with query string) for a route."
  [[route-name params query]]
  (when-let [template (get templates route-name)]
    (str (str/replace template #":([\w-]+)" (fn [[_ k]] (js/encodeURIComponent (str (get params (keyword k))))))
         (when (seq query)
           (str "?" (str/join "&" (for [[k v] query] (str (js/encodeURIComponent (name k)) "=" (js/encodeURIComponent (str v))))))))))

(flow/reg-sub ::current-route ::current-route)

(defn set-router
  "Installs the router (here, the route templates). Original: $db."
  [db router routes]
  (assoc db ::router router ::routes-internal routes ::router-started? false))
(flow/reg-event ::set-router set-router)

(defn install!
  "Original: the router setup before boot (main.js:186279)."
  []
  (flow/dispatch ::set-router {:templates templates} (vec (keys templates))))

(defn set-current-route [db route] (assoc db ::current-route route))
(flow/reg-event ::set-current-route set-current-route)

;; Navigating to an item route opens that item; other routes are ignored locally.
(defmulti go-route (fn [_db [route-name]] route-name))
(defmethod go-route :default [db _] db)

(defn go [db route]
  (go-route (set-current-route db route) route))
(flow/reg-event ::go go)

(defn preload-route [db _route] db)
(flow/reg-event ::preload-route preload-route)

;; Like go, replacing the history entry. Original: :red.router/replace.
(flow/reg-event ::replace go)
