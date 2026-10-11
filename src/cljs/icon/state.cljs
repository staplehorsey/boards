(ns icon.state
  "The icon library: an index of the icons (sets, search words, the partitions each
  icon is in) and the partitions themselves, JSON files with the icons' hiccup that are
  loaded on demand. Original: icon.state (main.js:229780-230330, 455080-455340).
  The original loads its index (/s/icons/icons_<hash>.json) and partitions from its own CDN,
  which can't be shipped. Here the same shapes come from the Lucide icon set (ISC license;
  tools/build-icons.mjs writes public/s/icons/lucide/): index.json has the original's
  keys (set-index, sets, tags, icons, aliases, group-labels, grouped-sets, descriptions)
  and a `partitions` map of partition -> JSON url, which the original has compiled in (nUd)."
  (:require [board.placeholder.state]
            [clojure.set :as set]
            [clojure.string :as str]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(def index-url
  "Original: the url in xUd."
  "/s/icons/lucide/index.json")

(def default-max-recent-icons "Original: OUd's default." 15)

(defn deco->prefix
  "The first letter of the partitions of a decoration: c, g or o. Original: lKd."
  [deco]
  (case deco :multicolor "c" :fill "g" "o"))

;; ---------------------------------------------------------------------------
;; The index

(flow/reg-sub ::root ::root)
(flow/reg-sub ::index (fn [root & _] (::index root)) [::root])
(flow/reg-sub ::index-loaded? (fn [index & _] (some? index)) [::index])
(flow/reg-sub ::icons (fn [index & _] (:icons index)) [::index])
(flow/reg-sub ::aliases (fn [index & _] (:aliases index)) [::index])
(flow/reg-sub ::partition-urls (fn [index & _] (:partitions index)) [::index])
(flow/reg-sub ::set-index (fn [index & _] (:set-index index)) [::index])
(flow/reg-sub ::sets (fn [index & _] (:sets index)) [::index])
(flow/reg-sub ::tags (fn [index & _] (:tags index)) [::index])
(flow/reg-sub ::descriptions (fn [index & _] (:descriptions index)) [::index])
(flow/reg-sub ::grouped-sets (fn [index & _] (set (:grouped-sets index))) [::index])
(flow/reg-sub ::icon-versions
              ;; The partitions an icon is in. Original: zUd.
              (fn [icons name] (get icons (keyword name)))
              [::icons])

(flow/reg-sub ::description
              ;; Original: GUd.
              (fn [descriptions name] (get descriptions (keyword name)))
              [::descriptions])

(defn- size-of-partition
  "\"o24-1\" -> 24. Original: Hna of the 2 characters after the style."
  [partition]
  (js/parseInt (subs partition 1 3) 10))

(defn- partitions-of
  "The partitions of `style` (c, g or o) among `versions`, with their sizes, smallest first.
  Original: TTd."
  [versions style]
  (->> versions
       (filter #(str/starts-with? % style))
       (map (fn [p] {:size (size-of-partition p) :partition p}))
       (sort-by :size)))

(defn- pick-partition
  "The smallest partition of `style` with at least `size`, or the largest. Original: UTd."
  [versions style size]
  (let [ps (partitions-of versions style)]
    (when (seq ps)
      (let [{p :partition s :size} (or (first (filter #(<= size (:size %)) ps)) (last ps))]
        [s p]))))

(defn match-icon
  "The partition to draw `icon-name` from for `size` and `deco`, looking at the other styles
  when the deco's has none. Original: zKd (gU)."
  [versions icon-name urls {:keys [size deco] :or {size 48 deco :multicolor}}]
  (let [style (deco->prefix deco)
        [source-size partition] (or (pick-partition versions style size)
                                    (when (not= style "g") (pick-partition versions "g" size))
                                    (when (not= style "o") (pick-partition versions "o" size))
                                    (when (not= style "c") (pick-partition versions "c" size)))]
    (when partition
      {:icon-name icon-name :icon-type (subs partition 0 1) :source-size source-size
       :partition partition :partition-url (get urls partition)})))

(flow/reg-sub ::match-icon
              ;; Original: gU (z9l).
              (fn [{:keys [versions urls]} icon-name opts] (match-icon versions icon-name urls opts))
              (fn [icon-name _opts] {:versions [::icon-versions icon-name] :urls [::partition-urls]}))

(defn- convert-index
  "The index of the JSON `o`, with its aliases among the icons. Original: fKd."
  [^js o]
  (let [keys* #(js->clj (js/Object.keys %))
        sets (into {} (map (fn [k] (let [[label names decos] (aget (aget o "sets") k)]
                                     [(keyword k) [label (set (array-seq names)) (set (array-seq decos))]])))
                   (keys* (aget o "sets")))
        icons (into {} (map (fn [k] [(keyword k) (vec (aget (aget o "icons") k))])) (keys* (aget o "icons")))
        aliases (aget o "aliases")
        icons (reduce (fn [icons alias]
                        (let [k (keyword alias)]
                          (if (contains? icons k)
                            icons
                            (if-let [versions (get icons (keyword (aget aliases alias)))] (assoc icons k versions) icons))))
                      icons (when aliases (keys* aliases)))]
    {:set-index (mapv keyword (array-seq (aget o "set-index")))
     :sets sets
     :tags (into {} (map (fn [k] [k (set (array-seq (aget (aget o "tags") k)))])) (keys* (aget o "tags")))
     :icons icons
     :aliases (into {} (map (fn [k] [(keyword k) (keyword (aget aliases k))])) (when aliases (keys* aliases)))
     :group-labels (into {} (map (fn [k] [(keyword k) (aget (aget o "group-labels") k)])) (keys* (aget o "group-labels")))
     :grouped-sets (vec (array-seq (aget o "grouped-sets")))
     :descriptions (into {} (map (fn [k] [(keyword k) (aget (aget o "descriptions") k)])) (keys* (aget o "descriptions")))
     :partitions (into {} (map (fn [k] [k (aget (aget o "partitions") k)])) (keys* (aget o "partitions")))}))

(defonce ^{:doc "partition -> icon name -> callbacks waiting for the icon to load. Original: lUd."}
  waiters (atom nil))

(defn wait-for-icon!
  "Calls `on-load` with the icon's hiccup once its partition loads."
  [partition icon-name on-load]
  (when on-load
    (swap! waiters update-in [partition icon-name] (fnil conj []) on-load)))

(declare load-icons)

(defn did-load-index
  "Original: vUd (and tYh, init-from-index, which the tests use)."
  [db {:keys [success body]}]
  (if success
    (let [db (-> db
                 (assoc-in [::root ::index] (convert-index body))
                 ;; Original: es on icon.state/did-load-index-hook.
                 (hooks/apply-hooks :icon.state/did-load-index-hook))]
      ;; Icons asked for before the index was there waited for a partition it names.
      (reduce (fn [db partition] (load-icons db partition)) db (keys @waiters)))
    (do (js/console.error "Error loading icon index" (pr-str body))
        db)))

(flow/reg-event ::did-load-index did-load-index)

(defn load-index!
  "Loads the icon index into the app db. Original: init (xUd), an event the original runs once
  signed in. This isn't an event here: the local app has no sign-in, so the reference never loads
  the index, and an event would show as a difference in what the two do at start."
  []
  ;; (Asking the server each time: the index isn't named by its content, and a copy a browser
  ;; kept from an earlier build names icon files that build renamed.)
  (-> (js/fetch index-url #js {:cache "no-cache"})
      (.then (fn [^js res] (if (.-ok res) (.json res) (throw (js/Error. (str "HTTP " (.-status res)))))))
      (.then #(swap! flow/app-db did-load-index {:success true :body %}))
      (.catch #(swap! flow/app-db did-load-index {:success false :body (.-message %)}))))

(defn init-from-index
  "Sets the index from a JS object, as loaded. Original: tYh."
  [db body]
  (did-load-index db {:success true :body body}))

(flow/reg-event ::init-from-index init-from-index)

;; ---------------------------------------------------------------------------
;; Partitions

(flow/reg-sub ::partitions (fn [root & _] (::partitions root)) [::root])
(flow/reg-sub ::loading? (fn [partitions & _] (boolean (some #{:loading} (vals partitions)))) [::partitions])

(defonce ^{:private true
           :doc "partition -> the [partitions urls] it was last requested against. The original
  sub is cached and re-runs (and asks again) only when those change; `flow/sub` isn't
  cached, so this keeps that."}
  requested (atom {}))

(flow/reg-sub ::partition-svgs
              ;; Original: jUd. Reading a partition that isn't there asks for it.
              (fn [{:keys [partitions urls]} partition]
                (let [v (get partitions partition)]
                  (cond
                    (#{:loading :error} v) nil
                    (some? v) v
                    :else (let [seen (get @requested partition)]
                            (when-not (and seen (identical? partitions (first seen)) (identical? urls (second seen)))
                              (swap! requested assoc partition [partitions urls])
                              (flow/dispatch ::load-icons partition :quiet))
                            nil))))
              (fn [_partition] {:partitions [::partitions] :urls [::partition-urls]}))

(defn- svg-of
  "The hiccup of icon `icon-name` in a partition's `svgs`. A partition has each icon under its
  own name; the names Lucide knows the icon by otherwise (the index's aliases) find it too."
  [svgs aliases icon-name]
  (let [k (keyword icon-name)]
    (or (get svgs k) (get svgs (get aliases k)))))

(flow/reg-sub ::icon-svg
              ;; Original: $W.kUd.
              (fn [{:keys [svgs aliases]} _partition icon-name] (svg-of svgs aliases icon-name))
              (fn [partition _icon-name] {:svgs [::partition-svgs partition] :aliases [::aliases]}))

(defn- hiccup
  "The JSON form of an icon (a tag name first, an object of attributes) as hiccup."
  [x]
  (cond
    (array? x)
    (if (string? (aget x 0))
      (into [(keyword (aget x 0))] (map hiccup) (array-seq x 1))
      (mapv hiccup (array-seq x)))
    (object? x)
    (into {} (map (fn [k] [(keyword k) (aget x k)])) (js->clj (js/Object.keys x)))
    :else x))

(defn- convert-partition [^js o]
  (into {} (map (fn [k] [(keyword k) (hiccup (aget o k))])) (js->clj (js/Object.keys o))))

(defn did-load-icons
  "Original: mUd (also resolves icons waiting on the partition)."
  [db partition {:keys [success body]}]
  (let [db (assoc-in db [::root ::partitions partition] (if success body :error))]
    (when success
      (when-let [waiting (get @waiters partition)]
        (doseq [[icon-name fs] waiting
                :let [svg (flow/sub db ::icon-svg partition icon-name)]
                :when svg
                f (remove nil? fs)]
          (js/setTimeout #(f svg)))
        (swap! waiters dissoc partition)))
    db))

(flow/reg-event ::did-load-icons did-load-icons)

(defn load-icons
  "Original: iUd."
  [db partition]
  (let [url (get (flow/sub db ::partition-urls) partition)]
    (if (or (get (flow/sub db ::partitions) partition) (not url))
      db
      (do (-> (js/fetch url)
              (.then (fn [^js res] (if (.-ok res) (.json res) (throw (js/Error. (str "HTTP " (.-status res)))))))
              (.then #(flow/dispatch ::did-load-icons partition {:success true :body (convert-partition %)}))
              (.catch #(flow/dispatch ::did-load-icons partition {:success false :body (.-message %)})))
          (assoc-in db [::root ::partitions partition] :loading)))))

(flow/reg-event ::load-icons load-icons)

;; ---------------------------------------------------------------------------
;; Icon colors

(def ^:private color-tokens
  "An item color -> [the token of its icon color, the one of an elevated surface]. Original: tTd."
  {:orange ["us-fg-icon-orange-33c1b3cd" "us-fg-icon-orange-elevated-7f78f6a8"]
   :dark-purple ["us-fg-icon-purple-bafc8056" "us-fg-icon-purple-elevated-6353cd0a"]
   :yellow ["us-fg-icon-yellow-2f8db32a" "us-fg-icon-yellow-elevated-65db4d86"]
   :green ["us-fg-icon-green-9818122f" "us-fg-icon-green-elevated-1b8d9da0"]
   :red ["us-fg-icon-red-974729e4" "us-fg-icon-red-elevated-4049d82e"]
   :blue ["us-fg-icon-blue-24547e4b" "us-fg-icon-blue-elevated-2be6dae0"]
   :pale-red ["us-fg-icon-crimson-64f5f23a" "us-fg-icon-crimson-elevated-4ab03eb8"]
   :dark-green ["us-fg-icon-dark-green-63622033" "us-fg-icon-dark-green-elevated-fc9cb012"]
   :whimsy-blue ["us-fg-icon-violet-a7b346d8" "us-fg-icon-violet-elevated-ea95dc0e"]
   :purple ["us-fg-icon-pink-4f1ae341" "us-fg-icon-pink-elevated-ae9d31a8"]
   :silver ["us-fg-icon-gray-d02435a8" "us-fg-icon-gray-elevated-638d1e16"]
   :brown ["us-fg-icon-brown-3b8beeaa" "us-fg-icon-brown-elevated-e3abd501"]})

(defn color-style
  "How to color an icon of item color `color`: {:color (a CSS var) :fill \"currentColor\"} for the
  item palette, else {:fill color-as-given}. Original: vTd (with uTd)."
  [color elevated?]
  (if-let [[token elevated-token] (get color-tokens color)]
    {:fill "currentColor" :color (str "var(--" (if elevated? elevated-token token) ")")}
    {:fill color}))

;; ---------------------------------------------------------------------------
;; Rendered icons (DOM). Original: NVd (rendered) and OVd (rendered-url).

(defn- recolor
  "`children` with the glyph color (#444) replaced by `color` and the knockout (white) by
  black when the color is white. Original: NTd with LTd."
  [children color]
  (let [knockout (when (= "#ffffff" (some-> color str str/lower-case)) "#000")
        swap-paint (fn [paint]
                     (cond (#{"#444" "#444444"} paint) color
                           (and knockout (= "white" paint)) knockout
                           :else paint))]
    (letfn [(walk [x]
              (cond
                (map? x) (cond-> x
                           (contains? x :fill) (update :fill swap-paint)
                           (contains? x :stroke) (update :stroke swap-paint))
                (vector? x) (mapv walk x)
                :else x))]
      (walk children))))

(defn- unique-ids
  "Ids and the references to them made unique with `suffix`, so several copies of an icon on a
  page don't share a gradient or clip path. Original: RTd (QTd, PTd)."
  [children suffix]
  (letfn [(ref [v] (if (and (string? v) (str/starts-with? v "url(#"))
                     (str/replace v #"url\(#([^)]+)\)" (fn [[_ id]] (str "url(#" id "-" suffix ")")))
                     v))
          (walk [x]
            (cond
              (map? x) (cond-> x
                         (:id x) (update :id #(str % "-" suffix))
                         (:clip-path x) (update :clip-path ref)
                         (:fill x) (update :fill ref)
                         (:stroke x) (update :stroke ref))
              (vector? x) (mapv walk x)
              :else x))]
    (walk children)))

(defn svg-hiccup
  "An <svg> of the icon `g` (a partition's hiccup, from a match of `source-size`). Original: EKd."
  [{:keys [g source-size icon-name x y size style class color title data-wc rotation deco]}]
  (let [color-children (cond-> (unique-ids g icon-name)
                         (and color (not= :multicolor deco)) (recolor color))]
    [:svg {:x x :y y :width size :height size :style style :class class :data-wc data-wc
           :transform (when (and rotation (not= 0 rotation)) (str "rotate(" rotation ")"))
           :viewBox (str "0 0 " source-size " " source-size)}
     (when title [:title title])
     color-children]))

(flow/reg-sub ::rendered
              ;; An <svg> of the icon, or nil while it isn't loaded. Original: NVd.
              (fn [{:keys [match svgs aliases]} icon-name {:keys [size deco] :or {size 16 deco :multicolor} :as opts}]
                (when (and match svgs)
                  (when-let [g (svg-of svgs aliases icon-name)]
                    (svg-hiccup (assoc opts :g g :source-size (:source-size match) :icon-name icon-name
                                       :size size :deco deco)))))
              (fn [icon-name {:keys [size deco] :or {size 16 deco :multicolor}}]
                (let [match [::match-icon icon-name {:size size :deco deco}]]
                  {:match match :svgs [::partition-svgs [::flow/lift :partition match]] :aliases [::aliases]})))

;; ---------------------------------------------------------------------------
;; Search

(flow/reg-sub ::recent-icons (fn [root & _] (::recent root)) [::root])
(flow/reg-sub ::max-recent-icons (fn [root & _] (::max-recent-icons root)) [::root])

(defn add-recent-icons
  "Puts `icon-names` at the front of the recent icons. Original: OUd."
  [db icon-names]
  (update-in db [::root ::recent]
             (fn [recent]
               (vec (take (or (flow/sub db ::max-recent-icons) default-max-recent-icons)
                          (distinct (concat icon-names recent)))))))

(flow/reg-event ::add-recent-icon
                ;; Original: PUd.
                (fn [db icon-name & _] (add-recent-icons db [icon-name])))

(defn- update-instance
  "Original: SUd."
  [db id k v]
  (assoc-in db [::root id k] v))

(flow/reg-sub ::instance-root
              ;; Original: RUd.
              (fn [root id] (get root id))
              [::root])

(flow/reg-sub ::icon-deco
              ;; Original: TUd.
              (fn [inst _] (or (:deco inst) :multicolor))
              (fn [id] [::instance-root id]))

(flow/reg-sub ::search-query
              ;; Original: UUd.
              (fn [inst _] (:query inst))
              (fn [id] [::instance-root id]))

(flow/reg-sub ::debounced-query
              ;; Original: WUd.
              (fn [inst _] (:debounced-query inst))
              (fn [id] [::instance-root id]))

(flow/reg-sub ::selected-set-id
              ;; Original: $Ud.
              (fn [inst _] (:selected-set-id inst))
              (fn [id] [::instance-root id]))

(flow/reg-sub ::presets
              ;; Original: wVd.
              (fn [inst _] (or (:presets inst) []))
              (fn [id] [::instance-root id]))

(flow/reg-sub ::focused-item
              ;; Original: kVd.
              (fn [inst _] (:focused inst))
              (fn [id] [::instance-root id]))

(flow/reg-sub ::normalized-search-query
              ;; Original: XUd (trimmed, lower case; nil when blank).
              (fn [q _] (some-> q str/trim not-empty str/lower-case))
              (fn [id] [::search-query id]))

(flow/reg-sub ::sets-first?
              ;; Whether the sets list goes above the icons. Original: YUd.
              (fn [q _] (some-> q str/trim not-empty boolean))
              (fn [id] [::debounced-query id]))

(flow/reg-sub ::query-keywords
              ;; Original: zVd.
              (fn [q _] (some-> q (str/split #" ") set))
              (fn [id] [::debounced-query id]))

(flow/reg-sub ::selected-set
              ;; Original: bVd (a set of the index).
              (fn [{:keys [id sets]} _]
                (when id
                  (let [[label icons decos] (get sets id)]
                    {:id id :label label :icons icons :supported-decos decos})))
              (fn [id] {:id [::selected-set-id id] :sets [::sets]}))

(flow/reg-sub ::sorted-sets
              ;; Original: cVd.
              (fn [{:keys [sets set-index]}]
                (map (fn [id]
                       (let [[label icons decos] (get sets id)]
                         {:id id :label label :icons icons :supported-decos decos}))
                     set-index))
              {:sets [::sets] :set-index [::set-index]})

(flow/reg-sub ::available-sets
              ;; The sets with icons in the picker's deco. Original: fVd.
              (fn [{:keys [sets deco]} _]
                (filter #(contains? (:supported-decos %) (deco->prefix deco)) sets))
              (fn [id] {:sets [::sorted-sets] :deco [::icon-deco id]}))

(flow/reg-sub ::icon-set
              ;; The set an icon is in. Original: gVd.
              (fn [sets name] (some #(when (contains? (:icons %) name) %) sets))
              [::sorted-sets])

(flow/reg-sub ::group-current-icons?
              ;; Whether the selected set is one whose icons come in labelled groups. Original: hVd.
              (fn [{:keys [grouped-sets selected-set-id]} _]
                (when selected-set-id (contains? grouped-sets (name selected-set-id))))
              (fn [id] {:grouped-sets [::grouped-sets] :selected-set-id [::selected-set-id id]}))

(defn keyword-icons
  "The names of the icons with a search word starting with `kw`, or named it. Original: tVd."
  [tags icons kw]
  (let [found (into #{} (comp (keep (fn [[k v]] (when (str/starts-with? k kw) v))) cat) tags)]
    (if (contains? found kw)
      found
      (if-let [n (some #(when (= kw %) %) (map name (keys icons)))] (conj found n) found))))

(flow/reg-sub ::keyword-icons
              (fn [{:keys [tags icons]} kw] (keyword-icons tags icons kw))
              {:tags [::tags] :icons [::icons]})

(flow/reg-sub ::icon-sets
              ;; The names of the icons of each search word. Original: sYl.
              (fn [{:keys [tags icons words]} _]
                (map #(keyword-icons tags icons %) words))
              (fn [id] {:tags [::tags] :icons [::icons] :words [::query-keywords id]}))

(defn- icon-entries [names] (map (fn [n] {:icon-name n}) names))

(flow/reg-sub ::filtered-icons
              ;; The icons of the picker, as {:icon-name}: those matching the search words and the selected
              ;; set, else the set's, else the recent ones, with the presets first; only those in the deco.
              ;; Original: rVd.
              (fn [{:keys [icon-sets show-presets? presets query-keywords selected-set recent-icons deco all-icons]} _]
                (let [names (cond
                              query-keywords
                              (let [sets (if selected-set (conj icon-sets (:icons selected-set)) icon-sets)
                                    found (apply set/intersection sets)]
                                ;; Icons named exactly as a search word go first.
                                (sort (fn [a b] (cond (contains? query-keywords a) -1 (contains? query-keywords b) 1 :else 0))
                                      found))
                              selected-set (sort (:icons selected-set))
                              :else recent-icons)
                      entries (icon-entries names)
                      entries (if show-presets? (concat presets entries) entries)
                      style (deco->prefix deco)]
                  (filter (fn [{:keys [icon-name]}]
                            (some #(str/starts-with? % style) (get all-icons (keyword icon-name))))
                          entries)))
              (fn [id]
                {:icon-sets [::icon-sets id] :show-presets? [::show-presets? id] :presets [::presets id]
                 :query-keywords [::query-keywords id] :selected-set [::selected-set id]
                 :recent-icons [::recent-icons] :deco [::icon-deco id] :all-icons [::icons]}))

(flow/reg-sub ::show-presets?
              ;; Original: yVd.
              (fn [{:keys [query selected-set-id]} _] (and (str/blank? query) (nil? selected-set-id)))
              (fn [id] {:query [::debounced-query id] :selected-set-id [::selected-set-id id]}))

(flow/reg-sub ::filtered-sets
              ;; The sets of the search, as listed when searching. Original: qVd.
              (fn [{:keys [selected-set-id query available]} _]
                (cond
                  selected-set-id nil
                  query (filter (fn [{:keys [label]}]
                                  (some #(str/starts-with? (str/lower-case %) query) (str/split label #"(/|\s)")))
                                available)
                  :else available))
              (fn [id] {:selected-set-id [::selected-set-id id] :query [::debounced-query id]
                        :available [::available-sets id]}))

(flow/reg-sub ::filtered-and-grouped-icons
              ;; The filtered icons by group label, the groups in order. Original: jVd.
              (fn [{:keys [icons labels]} _]
                (sort-by first (group-by #(get labels (keyword (:icon-name %))) icons)))
              (fn [id] {:icons [::filtered-icons id] :labels [::group-labels]}))

(flow/reg-sub ::focused-icon?
              ;; Original: lVd.
              (fn [focused _ icon] (and (= :icon (:type focused)) (= (:id focused) icon)))
              (fn [id _] [::focused-item id]))

(flow/reg-sub ::first-focused?
              ;; Original: mVd.
              (fn [{:keys [icons focused]} _] (= (:icon-name focused) (first icons)))
              (fn [id] {:icons [::filtered-icons id] :focused [::focused-item id]}))

(flow/reg-sub ::focused-set?
              ;; Original: nVd.
              (fn [focused _ set] (and (= :set (:type focused)) (= (:id focused) (:id set))))
              (fn [id _] [::focused-item id]))

(defn set-focused-item
  "Original: oVd (Gck)."
  [db id item]
  (update-instance db id :focused item))

(flow/reg-event ::set-focused-item set-focused-item)

(defn update-filters
  "Focuses the first set or icon of a search, or nothing. Sets the debounced query. Original: HVd."
  [db id & _]
  (let [sets (flow/sub db ::filtered-sets id)
        icons (flow/sub db ::filtered-icons id)
        query (flow/sub db ::normalized-search-query id)
        db (cond
             (and query (seq sets)) (set-focused-item db id {:type :set :id (:id (first sets))})
             (and query (seq icons)) (set-focused-item db id {:type :icon :id (first icons)})
             :else (set-focused-item db id nil))]
    (update-instance db id :debounced-query (flow/sub db ::normalized-search-query id))))

(flow/reg-event ::update-filters update-filters)

(defn set-selected-set-id
  "Original: IVd."
  [db id set-id]
  (-> (update-instance db id :selected-set-id set-id)
      (update-instance id :query nil)
      (update-filters id)))

(flow/reg-event ::set-selected-set-id set-selected-set-id)

(defn set-icon-deco
  "Original: JVd."
  [db id deco]
  (-> (update-instance db id :deco deco)
      (update-filters id)))

(flow/reg-event ::set-icon-deco set-icon-deco)

(defn search
  "Original: hWd. (The original also reports the search as a usage event.)"
  [db id query & {:keys [deco instant? selected-icon-name]}]
  (let [db (cond-> db
             (not instant?) (flow/dispatch-debounced 200 ::update-filters id :selected-icon-name selected-icon-name))
        db (cond-> (update-instance db id :query query)
             deco (update-instance id :deco deco))]
    (cond-> db
      instant? (update-filters id :selected-icon-name selected-icon-name))))

(flow/reg-event ::search search)

(defn move-focused-item
  "Moves the focus over the sets and icons by `direction` (:up :down :left :right) with `cols`
  icons to a row. Original: sVd."
  [db id direction cols]
  (let [set-ids (map :id (flow/sub db ::filtered-sets id))
        grouped? (flow/sub db ::group-current-icons? id)
        icons (if grouped? (flow/sub db ::filtered-and-grouped-icons id) (flow/sub db ::filtered-icons id))
        focused (flow/sub db ::focused-item id)]
    (if grouped?
      (let [groups (vec icons)
            group (some #(when (some (fn [i] (= i (:id focused))) (second %)) %) groups)]
        (if group
          (let [gi (.indexOf groups group)
                icons-of (vec (second group))
                pos (.indexOf icons-of (:id focused))
                k (+ pos (case direction :right 1 :left -1 :down cols :up (- cols)))
                new-gi (cond (neg? k) (max (dec gi) 0)
                             (> k (dec (count icons-of))) (min (inc gi) (dec (count groups)))
                             :else gi)
                new-icons (vec (second (nth groups new-gi)))
                last-i (dec (count new-icons))
                idx (cond (< new-gi gi) last-i (> new-gi gi) 0 :else (max 0 (min k last-i)))]
            (set-focused-item db id {:type :icon :id (nth new-icons idx)}))
          (set-focused-item db id {:type :icon :id (first (second (first groups)))})))
      (let [items (vec (if (flow/sub db ::sets-first? id) (concat set-ids icons) (concat icons set-ids)))]
        (if (seq items)
          (let [r (.indexOf items (:id focused))
                icon-focus? (= :icon (:type focused))
                k (case direction :right 1 :left -1 :down (if icon-focus? cols 1) :up (- (if icon-focus? cols 1)))
                k (if (neg? r) 0 (min (max (+ r k) 0) (dec (count items))))
                item (nth items k)
                icon? (some? (:icon-name item))
                item (if (and icon-focus? (not icon?))
                       (case direction :down (first set-ids) :up (last set-ids) item)
                       item)]
            (set-focused-item db id (if icon? {:type :icon :id item} {:type :set :id item})))
          db)))))

(flow/reg-event ::move-focused-item move-focused-item)

(defn reset-tool
  "Starts picker `id`: its presets, the icons that start as recent ones, the selected icons
  (which become recent), its decoration and search, and the board's placeholder.
  Options: :presets :default-icons :selected-icon-names :deco :max-recent-icons :default-search
  :autoselect-default-search? :on-select. Original: lU."
  [db id & {:keys [presets default-icons selected-icon-names deco max-recent-icons default-search
                   autoselect-default-search? on-select]}]
  (let [deco* (or deco (flow/sub db ::icon-deco id))
        selected (flow/sub db ::selected-set id)
        clear-set? (and selected (not (contains? (:supported-decos selected) (deco->prefix deco*))))
        db (if (and (seq default-icons) (empty? (flow/sub db ::recent-icons)))
             (assoc-in db [::root ::recent] (vec default-icons))
             db)
        db (update-instance db id :presets presets)
        db (assoc-in db [::root ::max-recent-icons] max-recent-icons)
        db (add-recent-icons db selected-icon-names)
        db (if clear-set? (update-instance db id :selected-set-id nil) db)
        db (search db id (or default-search "") :deco deco :instant? true)
        db (if (and default-search (empty? (flow/sub db ::filtered-icons id)))
             (search db id "" :deco deco :instant? true)
             db)
        db (board.placeholder.state/update-placeholder-object db nil)
        db (if (= 1 (count selected-icon-names))
             (set-focused-item db id {:type :icon :id {:icon-name (first selected-icon-names)}})
             db)]
    (if (and autoselect-default-search? default-search on-select)
      (if-let [first-icon (first (flow/sub db ::filtered-icons id))]
        (do (on-select (:icon-name first-icon))
            (set-focused-item db id {:type :icon :id first-icon}))
        db)
      db)))

(flow/reg-event ::reset-tool reset-tool)
