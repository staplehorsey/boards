(ns red.router
  "Routes as data, [route-name path-params query-params], and navigation.

  The original builds a reitit router from the full route table (main.js:453221).
  The local app has no teams, settings or account routes, so this table holds
  the item routes it uses and `url->route` matches URLs back to them."
  (:require [app.base :as base]
            [clojure.string :as str]
            [uni.flow :as flow]))

(def ^:private templates
  {:items.routes/->new-item "/new"
   :items.routes/->recent "/recent"
   :notifications.routes/->inbox "/inbox"
   :notifications.routes/->notification "/inbox/:notification-id"
   :settings.routes/->settings "/settings/:tab"
   :items.routes/->item "/:item-slug"
   :items.routes/->item-with-workspace-key "/:workspace-key/:item-slug"
   :items.routes/->workspace-home "/:workspace-key"})

(defn path
  "The URL path (with query string) for a route, under the app's base
  (app.base)."
  [[route-name params query]]
  (when-let [template (get templates route-name)]
    (str base/path
         (str/replace template #":([\w-]+)" (fn [[_ k]] (js/encodeURIComponent (str (get params (keyword k))))))
         (when (seq query)
           (str "?" (str/join "&" (for [[k v] query] (str (js/encodeURIComponent (name k)) "=" (js/encodeURIComponent (str v))))))))))

(defn url->route
  "The route a URL path (with an optional query string) names, matched against
  the templates in order of specificity; nil when none matches. The inverse of
  `path`. Original: heb (main.js:186303 reads the matched route)."
  [url]
  (let [[p q] (str/split (base/strip (or url "")) #"\?" 2)
        segments (vec (remove str/blank? (str/split p #"/")))
        decode #(js/decodeURIComponent %)
        query (when-not (str/blank? q)
                (into {} (for [pair (str/split q #"&")
                               :let [[k v] (str/split pair #"=" 2)]]
                           [(keyword (decode k)) (decode (or v ""))])))
        route (fn [name params] (cond-> [name params] query (conj query)))]
    (case (count segments)
      1 (condp = (first segments)
          "new" (route :items.routes/->new-item {})
          "recent" (route :items.routes/->recent {})
          "inbox" (route :notifications.routes/->inbox {})
          (route :items.routes/->item {:item-slug (decode (first segments))}))
      2 (case (first segments)
          "inbox" (route :notifications.routes/->notification {:notification-id (decode (second segments))})
          "settings" (route :settings.routes/->settings {:tab (decode (second segments))})
          (route :items.routes/->item-with-workspace-key
                 {:workspace-key (decode (first segments)) :item-slug (decode (second segments))}))
      nil)))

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
