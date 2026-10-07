(ns template.builtin
  "The built-in templates: a starter set that comes with the app, as data (template.builtin.data.*),
  listed in the template browser and the templates sidebar beside the user's own, in every edition.
  They are not items of the library: each is a map that looks like a template board (its title,
  description and tags), its objects made from the data when they are needed, for the thumbnail, the
  preview and Use. A server hides them with BUILTIN_TEMPLATES=off (account.get-user then says
  `builtin-templates?: false`)."
  (:require [account.state.user]
            [board.share.out :as out]
            [clojure.string :as str]
            [color-mode.state]
            [reagent.core :as r]
            [template.builtin.build :as build]
            [template.builtin.data.diagrams :as diagrams]
            [template.builtin.data.strategy :as strategy]
            [template.builtin.data.team :as team]
            [uni.flow :as flow]))

(defn- id-of
  "A fixed id for a template, from its key, so what the app remembers of it (the last used) holds."
  [key]
  (let [h (js/Math.abs (hash (name key)))
        hex (-> (.toString h 16) (str/replace #"[^0-9a-f]" "0"))
        pad (str (apply str (repeat (max 0 (- 12 (count hex))) "0")) hex)]
    (uuid (str "b17e1a7e-0000-4000-8000-" (subs pad 0 12)))))

(def specs
  "Every built-in template's data: {:key :name :description :tags :objects}."
  (vec (concat team/templates strategy/templates diagrams/templates)))

(defn- as-item [{:keys [key name description tags]}]
  {:item-id (id-of key) :item-type :file :builtin-key key
   :data {:file-type :board :title name :description description :tags (vec tags) :template? true :builtin? true}})

(def all-items
  "The built-in templates as items."
  (mapv as-item specs))

(defn builtin?
  "Whether `item` is a built-in template."
  [item]
  (boolean (get-in item [:data :builtin?])))

(def ^:private by-id (into {} (map (juxt :item-id identity)) all-items))
(def ^:private spec-by-key (into {} (map (juxt :key identity)) specs))

(defn item-by-id [id] (get by-id id))

(defn tips?
  "Whether built-in template `item` has tips in it."
  [item]
  (boolean (some :tip? (:objects (spec-by-key (:builtin-key item))))))

(flow/reg-sub ::enabled?
              ;; Whether the set shows: unless the server says not (always, locally). The differential
              ;; harness (window.__parity) compares with the original, which has no standard library
              ;; to show without its server, so there the set is off unless the state says it is on.
              (fn [user]
                (let [v (get user :builtin-templates?)]
                  (if (some? v) v (not (some? (.-__parity js/window))))))
              [:account.state.user/user])

(flow/reg-sub ::items
              ;; The built-in templates there are to use.
              (fn [enabled?] (if enabled? all-items []))
              [::enabled?])

(defn children
  "{:objects :table-items} of built-in template `item` for board `file-id`."
  [db file-id item]
  (build/objects db file-id (:objects (spec-by-key (:builtin-key item)))))

;; ---------------------------------------------------------------------------
;; The picture of a template

(defonce ^{:doc "{[id size] {:mode :url}}: the pictures of the templates made so far."} images (r/atom {}))
(defonce ^:private busy (atom #{}))

(def ^:private sizes
  {:card {:scale 2 :max-pixels (* 512 512)}
   :preview {:scale 2 :max-pixels (* 1600 900)}})

(defn refresh-image!
  "Makes the picture of built-in template `item` (:card or :preview size) unless it is there; read
  `images`."
  [item size]
  (let [db @flow/app-db
        k [(:item-id item) size]
        mode (flow/sub db :color-mode.state/effective-color-mode)]
    (when (and (not (contains? @busy k)) (not= mode (:mode (get @images k))))
      (swap! busy conj k)
      (js/setTimeout
       (fn []
         (let [file-id (random-uuid)
               {:keys [objects table-items]} (children db file-id item)
               kids (into {} (map (juxt :item-id identity)) (concat objects table-items))]
           (-> (out/render-image kids (merge {:frame-names? true :color-mapping (out/color-mapping db file-id)
                                              :on-load (fn [] (swap! images dissoc k))}
                                             (get sizes size)))
               (.then (fn [blob]
                        (let [old (get-in @images [k :url])]
                          (swap! images assoc k {:mode mode :url (when blob (js/URL.createObjectURL blob))})
                          (when old (js/URL.revokeObjectURL old)))))
               (.catch #(js/console.warn "Template picture unavailable" %))
               (.finally #(swap! busy disj k)))))
       0))))

