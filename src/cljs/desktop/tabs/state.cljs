(ns desktop.tabs.state
  "Tabs of the desktop app: each tab is a place in the app (a path), with its
  own pane (a layout slot, so a board keeps its view when you come back to
  it) and its own back and forward history (desktop.tabs.history.state).
  Original: desktop.tabs.state (main.js:235343-235797, 457606-457724).

      {::root {:all-tabs {workspace-id {:tabs [{:id :path :pinned?} …] :active-tab-id id}}
               :drag-data {:id :tab-rects [{:x :width} …] :offsets [dx …] :dropping?}}}

  Pinned tabs come first. The tabs of each workspace are kept on this
  computer (localStorage), as the original did. A tab's path is the address
  of what it shows; switching tabs goes there (red.router)."
  (:require [app.pane.layout.state :as layout]
            [cljs.reader :as reader]
            [desktop.tabs.history.state :as history]
            [items.model]
            [items.state :as items]
            [items.state.select]
            [items.url]
            [desktop.window]
            [red.router :as router]
            [uni.flow :as flow]
            [workspace.state.get]))

(def max-tabs
  "Original: T9d, 40."
  40)

(def max-history
  "Entries of back history kept per tab. Original: m$d, 128."
  128)

(defn- storage-key
  "Each window keeps its own tabs (the original suffixed the key with the
  window's id); the main window's key has none."
  []
  (str "boardsDesktopTabs" (some->> (desktop.window/window-key) (str "-"))))

(defn update-root
  "Original: D9d."
  [db f & args]
  (update db ::root #(apply f % args)))

(flow/reg-sub ::root ::root)
(flow/reg-event ::update-root update-root)

;; ---------------------------------------------------------------------------
;; Where things are

(defn- workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

(defn- home-path
  "The workspace's My boards. (The original's new tab opened its new-tab page.)"
  [db]
  (let [section (some->> (get-in db [:user :workspaces])
                         (some #(when (= (workspace-id db) (:workspace-id %)) %))
                         :private-section-id
                         (items/get-item db))]
    (or (some-> section (items.url/labeled-route {}) router/path) "/")))

(defn current-path
  "The address of what the app shows: the selected item's, else the
  current route's. Original: the router's current route ($W.Zt of Wt)."
  [db]
  (let [selected (some->> (:items.state.select/selected-item-id db) (items/get-item db))]
    (or (some-> selected (items.url/labeled-route {}) router/path)
        (some-> (:red.router/current-route db) router/path)
        (home-path db))))

(defn- pathname [path] (first (.split (str path) #"[?#]")))

;; ---------------------------------------------------------------------------
;; Saved tabs

(defn- load-saved
  "The tabs kept on this computer, by workspace, dropping anything malformed.
  Original: z9d."
  []
  (try
    (let [saved (some-> (js/localStorage.getItem (storage-key)) reader/read-string)]
      (when (map? saved)
        (into {}
              (for [[ws data] saved
                    :let [tabs (filterv #(and (uuid? (:id %)) (string? (:path %))) (:tabs data))]
                    :when (and (uuid? (:active-tab-id data)) (seq tabs))]
                [ws (assoc data :tabs tabs)]))))
    (catch :default _ nil)))

(defonce ^:private saved (delay (load-saved)))

(defn- normalize
  "The active tab is one of the tabs. Original: x9d."
  [{:keys [tabs active-tab-id] :as data}]
  (if (or (empty? tabs) (some #(= active-tab-id (:id %)) tabs))
    data
    (assoc data :active-tab-id (:id (first tabs)))))

(defn all-tabs
  "Original: A9d."
  [db]
  (or (get-in db [::root :all-tabs]) @saved {}))

(defn workspace-tab-data
  "This workspace's tabs, or one tab showing the current place. Original: C9d."
  [db]
  (normalize (or (get (all-tabs db) (workspace-id db))
                 (let [id (or (get-in db [::root :default-id]) (random-uuid))]
                   {:tabs [{:id id :path (current-path db)}] :active-tab-id id}))))

(defn- save-workspace-tab-data
  "Original: E9d."
  [db data]
  (let [all (assoc (all-tabs db) (workspace-id db) data)]
    (try (js/localStorage.setItem (storage-key) (pr-str all)) (catch :default _ nil))
    (update-root db assoc :all-tabs all)))

(defn tabs [db] (:tabs (workspace-tab-data db)))
(defn active-tab-id [db] (:active-tab-id (workspace-tab-data db)))
(defn tab-by-id [db id] (some #(when (= id (:id %)) %) (tabs db)))
(defn tab-index-by-id [db id] (first (keep-indexed #(when (= id (:id %2)) %1) (tabs db))))
(defn active-tab [db] (tab-by-id db (active-tab-id db)))
(defn can-create-tab? [db] (< (count (tabs db)) max-tabs))
(defn multiple-tabs? [db] (> (count (tabs db)) 1))
(defn pinned-tab-count [db] (count (filter :pinned? (tabs db))))

(defn tab-by-keyboard-index
  "Tab `n` (1-based), or the last one when there are fewer. Original: M9d."
  [db n]
  (let [ts (tabs db)] (get ts (dec n) (peek ts))))

(defn prev-tab-id [db id]
  (let [i (tab-index-by-id db id)] (when (and i (pos? i)) (:id (get (tabs db) (dec i))))))

(defn next-tab-id [db id]
  (let [i (tab-index-by-id db id) ts (tabs db)] (when (and i (< i (dec (count ts)))) (:id (get ts (inc i))))))

(defn can-close-other-tabs?
  "Original: v$d."
  [db id]
  (and (multiple-tabs? db) (boolean (some #(and (not (:pinned? %)) (not= id (:id %))) (tabs db)))))

(defn tab-item-id
  "The item a tab shows, from its path. Original: V9d."
  [db {:keys [path]}]
  (let [route (router/url->route path)]
    (when (#{:items.routes/->item :items.routes/->item-with-workspace-key} (first route))
      (let [short-id (items.url/short-id-from-slug (:item-slug (second route)))]
        (some #(when (= short-id (items.model/short-id (:item-id %))) (:item-id %)) (items/all-items db))))))

(flow/reg-sub ::all-tabs (fn [db] (all-tabs db)))
(flow/reg-sub ::tabs (fn [db] (tabs db)))
(flow/reg-sub ::tab-count count [::tabs])
(flow/reg-sub ::tab-ids (fn [ts] (mapv :id ts)) [::tabs])
(flow/reg-sub ::active-tab-id (fn [db] (active-tab-id db)))
(flow/reg-sub ::tab-by-id (fn [db id] (tab-by-id db id)))
(flow/reg-sub ::tab-index-by-id (fn [db id] (tab-index-by-id db id)))
(flow/reg-sub ::active-tab (fn [db] (active-tab db)))
(flow/reg-sub ::active-tab? (fn [active id] (= active id)) [::active-tab-id])
(flow/reg-sub ::multiple-tabs? (fn [db] (multiple-tabs? db)))
(flow/reg-sub ::can-create-tab? (fn [db] (can-create-tab? db)))
(flow/reg-sub ::can-close-tab? (fn [db _] (multiple-tabs? db)))
(flow/reg-sub ::can-close-other-tabs? (fn [db id] (can-close-other-tabs? db id)))
(flow/reg-sub ::pinned-tab-count (fn [db] (pinned-tab-count db)))
(flow/reg-sub ::tab-item-id (fn [db id] (some->> (tab-by-id db id) (tab-item-id db))))
(flow/reg-sub ::back-button-enabled? (fn [db] (flow/sub db ::history/can-go-back? (active-tab-id db))))
(flow/reg-sub ::forward-button-enabled? (fn [db] (flow/sub db ::history/can-go-forward? (active-tab-id db))))
(flow/reg-sub ::can-reopen-tabs? (fn [db] (and (can-create-tab? db) (flow/sub db ::history/anything-to-reopen?))))

;; ---------------------------------------------------------------------------
;; Panes and navigation

(defn- slot-id
  "A tab's pane slot. Original: H9d."
  [db tab-id]
  (when-let [ws (workspace-id db)] [ws tab-id]))

(defn- remove-pane-slots
  "Forgets the panes of closed tabs. Original: ymc
  (app.pane.layout.state/remove-pane-slots)."
  [db slots]
  (if (seq slots)
    (update-in db [::layout/root :panes-by-slot] #(apply dissoc % slots))
    db))

(defn set-tabs
  "This workspace's tabs become `new-tabs`; closed tabs' panes go. Original: I9d."
  [db new-tabs]
  (let [data (workspace-tab-data db)
        kept (set (map :id new-tabs))
        gone (keep #(when-not (kept (:id %)) (slot-id db (:id %))) (:tabs data))]
    (-> db
        (save-workspace-tab-data (normalize (assoc data :tabs (vec new-tabs))))
        (remove-pane-slots gone))))

(defn go-to-tab-url
  "Shows `path`. Original: Q9d."
  [db path]
  (if-let [route (router/url->route path)]
    (router/go db route)
    db))

(flow/reg-event ::go-to-tab-url go-to-tab-url)

(defn- set-active-tab-path
  "The active tab now shows `path`. Original: R9d."
  [db path]
  (if-let [i (tab-index-by-id db (active-tab-id db))]
    (set-tabs db (assoc-in (tabs db) [i :path] path))
    db))

(defn- activate-slot
  "Original: J9d."
  [db tab-id]
  (if-let [slot (slot-id db tab-id)]
    (-> (layout/set-active-pane-slot-id db slot)
        (save-workspace-tab-data (assoc (workspace-tab-data db) :active-tab-id tab-id)))
    db))

(defn set-active-tab-id
  "Shows tab `tab-id`: its pane, at its path. Original: k$d."
  [db tab-id]
  (let [current (active-tab db)]
    (if (and tab-id (not= tab-id (:id current)) (slot-id db tab-id))
      (let [{:keys [path]} (tab-by-id db tab-id)
            pane (get-in db [::layout/root :panes-by-slot (slot-id db tab-id)])
            here (current-path db)]
        (if path
          (let [db (activate-slot db tab-id)]
            (if (or (not= path here) (nil? pane)) (go-to-tab-url db path) db))
          db))
      db)))

(flow/reg-event ::set-active-tab-id set-active-tab-id)

(defn init
  "At start: the active tab's pane slot, and the place shown kept as the
  active tab's path. Original: l$d."
  [db]
  (let [here (current-path db)
        data (workspace-tab-data db)
        db (if (get (all-tabs db) (workspace-id db)) db (save-workspace-tab-data db data))
        active (active-tab db)
        shown (flow/sub db ::layout/active-pane)
        db (if-let [slot (some->> (:id active) (slot-id db))]
             ;; What the app shows now moves into the active tab's slot.
             (let [from (layout/active-pane-slot-id (::layout/root db))]
               (cond-> db
                 (and shown (not= from slot) (nil? (get-in db [::layout/root :panes-by-slot slot])))
                 (-> (update-in [::layout/root :panes-by-slot] #(-> % (dissoc from) (assoc slot shown)))
                     (update ::layout/root dissoc :pane))
                 true (layout/set-active-pane-slot-id slot)))
             db)]
    (if (and here (not= "/" here) (not= here (:path active)))
      (set-active-tab-path db here)
      db)))

(flow/reg-event ::init init)

(defn on-navigate
  "The app went to `path`: the active tab follows, and, when `push?`, its
  back history gets the step (and its forward history is dropped).
  Original: m$d."
  [db path push?]
  (let [{:keys [id] old :path} (active-tab db)]
    (if (or (nil? id) (= (pathname old) (pathname path)))
      db
      (let [db (set-active-tab-path db path)]
        (if push?
          (let [steps (flow/sub db ::history/history id)]
            (if (= path (:new-path (peek steps)))
              db
              (let [steps (conj steps {:old-path old :new-path path})
                    steps (if (<= (count steps) max-history) steps (vec (rest steps)))]
                (-> db
                    (history/update-root assoc-in [:history id] steps)
                    (history/update-root update :forward-history dissoc id)))))
          (let [steps (flow/sub db ::history/history id)]
            (if (seq steps)
              (history/update-root db assoc-in [:history id] (conj (pop steps) (assoc (peek steps) :new-path path)))
              db)))))))

(flow/reg-event ::on-navigate on-navigate)

(defn- go-to-step [db path]
  (go-to-tab-url (set-active-tab-path db path) path))

(defn back
  "Original: a$d."
  [db]
  (let [id (active-tab-id db)
        steps (flow/sub db ::history/history id)]
    (if-let [step (peek steps)]
      (-> (go-to-step db (:old-path step))
          (history/update-root assoc-in [:history id] (pop steps))
          (history/update-root assoc-in [:forward-history id] (conj (flow/sub db ::history/forward-history id) step)))
      db)))

(defn forward
  "Original: c$d."
  [db]
  (let [id (active-tab-id db)
        steps (flow/sub db ::history/forward-history id)]
    (if-let [step (peek steps)]
      (-> (go-to-step db (:new-path step))
          (history/update-root assoc-in [:forward-history id] (pop steps))
          (history/update-root assoc-in [:history id] (conj (flow/sub db ::history/history id) step)))
      db)))

(flow/reg-event ::back back)
(flow/reg-event ::forward forward)

;; ---------------------------------------------------------------------------
;; Tabs

(defn new-tab
  "A new tab after the others, showing My boards. Original: n$d (whose new
  tab showed the new-tab page)."
  [db]
  (if (can-create-tab? db)
    (let [id (random-uuid)]
      (-> (set-tabs db (conj (tabs db) {:id id :path (home-path db)}))
          (set-active-tab-id id)))
    db))

(flow/reg-event ::new-tab new-tab)

(defn open-in-new-tab
  "Opens `route` in a new tab, showing it when `activate?`. Original: A$d."
  [db route activate?]
  (if (can-create-tab? db)
    (let [id (random-uuid)
          db (set-tabs db (conj (tabs db) {:id id :path (router/path route)}))]
      (if activate? (set-active-tab-id db id) db))
    db))

(flow/reg-event ::open-in-new-tab open-in-new-tab)

(defn close-tab
  "Closes tab `id` (never the last one); the next tab, else the previous, is
  shown if it was. Original: s$d."
  [db id]
  (if-let [tab (and (multiple-tabs? db) (tab-by-id db id))]
    (let [db (if (= id (active-tab-id db))
               (set-active-tab-id db (or (next-tab-id db id) (prev-tab-id db id)))
               db)
          db (cond-> db (= id (get-in db [::root :drag-data :id])) (update-root dissoc :drag-data))]
      (-> (set-tabs db (filterv #(not= id (:id %)) (tabs db)))
          (history/on-tabs-closed [tab])))
    db))

(flow/reg-event ::close-tab close-tab)

(defn close-active-tab [db] (close-tab db (active-tab-id db)))
(flow/reg-event ::close-active-tab close-active-tab)

(defn close-other-tabs
  "Closes every tab but `id` and the pinned ones. Original: w$d."
  [db id]
  (if (can-close-other-tabs? db id)
    (let [active (active-tab db)
          switch? (and (not= id (:id active)) (not (:pinned? active)))
          {keep true close false} (group-by #(boolean (or (:pinned? %) (= id (:id %)))) (tabs db))]
      (-> (set-tabs (if switch? (set-active-tab-id db id) db) (vec keep))
          (history/on-tabs-closed (vec close))))
    db))

(flow/reg-event ::close-other-tabs close-other-tabs)

(defn duplicate-tab
  "A copy of tab `id` right after it, shown. Original: x$d."
  [db id]
  (if-let [tab (and (can-create-tab? db) (tab-by-id db id))]
    (let [copy (assoc tab :id (random-uuid))
          [before after] (split-at (inc (tab-index-by-id db id)) (tabs db))]
      (-> (set-tabs db (vec (concat before [copy] after)))
          (set-active-tab-id (:id copy))))
    db))

(flow/reg-event ::duplicate-tab duplicate-tab)

(defn show-next-tab
  "The next tab, or the first after the last. Original: y$d."
  [db]
  (set-active-tab-id db (or (next-tab-id db (active-tab-id db)) (:id (first (tabs db))))))

(defn show-previous-tab
  "Original: z$d."
  [db]
  (set-active-tab-id db (or (prev-tab-id db (active-tab-id db)) (:id (peek (tabs db))))))

(flow/reg-event ::show-next-tab show-next-tab)
(flow/reg-event ::show-previous-tab show-previous-tab)

(defn toggle-tab-pinned
  "Pins or unpins tab `id`; pinned tabs come first. Original: C$d."
  [db id]
  (set-tabs db (vec (sort-by #(if (:pinned? %) -1 1)
                             (map #(if (= id (:id %))
                                     (if (:pinned? %) (dissoc % :pinned?) (assoc % :pinned? true))
                                     %)
                                  (tabs db))))))

(flow/reg-event ::toggle-tab-pinned toggle-tab-pinned)

(defn select-tab-n [db n] (set-active-tab-id db (:id (tab-by-keyboard-index db n))))
(defn select-last-tab [db] (set-active-tab-id db (:id (peek (tabs db)))))
(flow/reg-event ::select-tab-n select-tab-n)
(flow/reg-event ::select-last-tab select-last-tab)

(defn reopen-last-closed-tabs
  "Brings back the tabs closed last (with their histories). Original: f$d/r9d."
  [db]
  (let [closed (flow/sub db ::history/closed-tabs)]
    (if-let [batch (and (can-create-tab? db) (peek closed))]
      (let [db (reduce (fn [db {:keys [tab history forward-history]}]
                         (-> db
                             (history/update-root assoc-in [:history (:id tab)] history)
                             (history/update-root assoc-in [:forward-history (:id tab)] forward-history)))
                       (history/update-root db assoc :closed-tabs (pop closed))
                       batch)]
        (set-tabs db (vec (take max-tabs (concat (tabs db) (map :tab batch))))))
      db)))

(flow/reg-event ::reopen-last-closed-tabs reopen-last-closed-tabs)

;; ---------------------------------------------------------------------------
;; Dragging a tab to another place. Original: F$d, T$d, U$d, V$d with P$d, R$d.

(defn new-order
  "Where each tab goes (a vector: old index -> new index) when tab `index`
  is dragged by `dx`, given the tabs' `rects` ({:x :width}). A tab passes
  another once it covers half of it. Original: P$d."
  [dx index rects]
  (let [n (count rects)
        {:keys [x width]} (get rects index)
        left (+ x dx)
        target (or (first (keep-indexed (fn [i r] (when (and (< i index) (< left (+ (:x r) (/ width 2)))) i)) rects))
                   (last (keep-indexed (fn [i r] (when (and (> i index) (> left (- (:x r) (/ width 2)))) i)) rects))
                   index)]
    (mapv (fn [t] (cond
                    (= t index) target
                    (and (< t index) (>= t target)) (inc t)
                    (and (> t index) (<= t target)) (dec t)
                    :else t))
          (range n))))

(defn- clamp-dx
  "A pinned tab moves among the pinned ones, any other among the others."
  [dx index rects pinned]
  (let [group (if (< index pinned) (subvec rects 0 pinned) (subvec rects pinned))
        {:keys [x]} (get rects index)]
    (if (empty? group)
      0
      (-> dx (max (- (:x (first group)) x)) (min (- (:x (peek group)) x))))))

(defn drag-offsets
  "Each tab's shift while tab `index` is dragged by `dx`: the dragged one
  follows the pointer, the others make room. Original: R$d."
  [dx index rects pinned]
  (let [dx (clamp-dx dx index rects pinned)
        order (new-order dx index rects)
        by-new (sort-by #(get order %) (range (count rects)))
        start (:x (first rects))
        new-x (second (reduce (fn [[x acc] i] [(+ x (:width (get rects i))) (assoc acc i x)]) [start {}] by-new))]
    (mapv (fn [i] (if (= i index) dx (- (get new-x i) (:x (get rects i))))) (range (count rects)))))

(defn start-drag [db id rects] (update-root db assoc :drag-data {:id id :tab-rects (vec rects)}))
(flow/reg-event ::start-drag start-drag)

(defn move-tab
  "Original: T$d."
  [db dx id]
  (if-let [i (tab-index-by-id db id)]
    (update-root db assoc-in [:drag-data :offsets]
                 (drag-offsets dx i (get-in db [::root :drag-data :tab-rects]) (pinned-tab-count db)))
    db))

(flow/reg-event ::move-tab move-tab)

(defn drop-tab
  "The pointer let go: the tab settles where it goes. Original: U$d."
  [db id]
  (if-let [i (tab-index-by-id db id)]
    (let [{:keys [tab-rects offsets]} (get-in db [::root :drag-data])
          dx (get offsets i 0)
          order (new-order dx i tab-rects)
          new-x (:x (get tab-rects (get order i)))]
      (update-root db update :drag-data assoc :dropping? true
                   :offsets (assoc (vec offsets) i (- (or new-x 0) (:x (get tab-rects i))))))
    (update-root db dissoc :drag-data)))

(flow/reg-event ::drop-tab drop-tab)

(defn move-tab-finish
  "The tabs take their new order. Original: V$d."
  [db id]
  (let [{:keys [tab-rects offsets]} (get-in db [::root :drag-data])
        i (tab-index-by-id db id)]
    (if (and i (seq tab-rects))
      (let [order (new-order (get offsets i 0) i tab-rects)
            reordered (mapv second (sort-by first (map-indexed (fn [old tab] [(get order old) tab]) (tabs db))))]
        (-> (update-root db dissoc :drag-data)
            (set-tabs reordered)))
      (update-root db dissoc :drag-data))))

(flow/reg-event ::move-tab-finish move-tab-finish)

(flow/reg-sub ::drag-data (fn [root] (:drag-data root)) [::root])
(flow/reg-sub ::any-drag? some? [::drag-data])
(flow/reg-sub ::dragged-tab? (fn [d id] (and d (= id (:id d)) (not (:dropping? d)))) [::drag-data])
(flow/reg-sub ::dropped-tab? (fn [d id] (and d (= id (:id d)) (boolean (:dropping? d)))) [::drag-data])
(flow/reg-sub ::drag-offset-at (fn [db id] (let [i (tab-index-by-id db id)] (when i (get-in db [::root :drag-data :offsets i])))))
