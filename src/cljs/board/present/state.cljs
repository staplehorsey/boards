(ns board.present.state
  "Presenting a board: its views are its sections and its top-level frames, in
  presentation order; the slides are the views not skipped. A viewport presents
  while its viewport data holds a ::presentation ({:slide-id id}); the viewport
  then shows only the current slide's objects, filled with its color.
  Original: board.present.state (main.js:203704-203737, 214603-214749,
  446310-446403)."
  (:require [board.object.model :refer [frame?]]
            [board.object.state.bounds]
            [board.grid.state]
            [board.viewport.pan.state]
            [board.viewport.scrollbar.api]
            [board.present.api :as api]
            [board.selection.state :as selection]
            [board.viewport-data.state :as viewport-data]
            [board.viewport.state :as viewport]
            [color-mode.state]
            [geom.rect]
            [items.state]
            [reagent.core :as r]
            [red.hooks :as hooks]
            [red.platform :as platform]
            [theme.model.token :as token]
            [theme.state]
            [uni.flow :as flow]))

;; ---------------------------------------------------------------------------
;; Views

(defn section? "Original: tF." [o] (boolean (and (frame? o) (get-in o [:data :section]))))

(def ^:private order-epoch "Original: M7b." (.getTime (js/Date. 1638316800000)))

(defn- created-ms [o] (some-> (:created o) .getTime))

(defn view-order
  "A view's order: its saved presentation order, else from when it was made.
  Original: N7b."
  [o]
  (or (get-in o [:data :presentation :order])
      [(quot (- (or (created-ms o) order-epoch) order-epoch) 1000)]))

(defn compare-orders
  "Orders are vectors compared element-wise, a prefix first. Original: GB."
  [a b]
  (if (and (vector? a) (vector? b))
    (let [n (count a) m (count b)]
      (if (= n m)
        (compare a b)
        (let [k (min n m) a' (subvec a 0 k) b' (subvec b 0 k)]
          (if (= a' b') (compare n m) (compare a' b')))))
    0))

(defn order-between
  "An order between `a` and `b` (either may be nil for an end). Original: gOb."
  [a b]
  (cond
    (nil? b) [(inc (or (first a) 0))]
    (nil? a) [(dec (first b))]
    (pos? (compare-orders a b)) [(inc (first a))]
    :else (loop [i 0]
            (if-let [x (get a i)]
              (let [x (inc x) y (get b i)]
                (if (or (nil? y) (< x y))
                  (conj (subvec a 0 i) x)
                  (recur (inc i))))
              (if-let [y (get b i)]
                (conj (subvec a 0 i) (dec y))
                (conj (subvec a 0 i) 1))))))

(defn view
  "A frame object as a view, unless deleted. Original: W7b."
  [o]
  (when (and (frame? o) (not (contains? o :deleted)))
    (let [skip? (boolean (get-in o [:data :presentation :skip?]))
          section (section? o)]
      {:view-id (:item-id o)
       :view-type (if section :section :frame)
       :icon (case [section skip?]
               [true false] :section-20
               [true true] :present-section-skip-20
               [false false] :obj-wireframe-frames-20
               [false true] :present-frame-skip-20)
       :title (get-in o [:data :text])
       :rect (get-in o [:data :rect])
       :order (view-order o)
       :skip? skip?})))

(defn- sort-views
  "Original: X7b."
  [views]
  (->> views (sort-by #(str (:view-id %))) (sort-by :order compare-orders)))

(defn- root-object-ids
  "Objects without a parent object. Original: :board.parent.state.index/root-object-ids."
  [children]
  (set (for [[id o] children :when (and (not (:deleted o)) (nil? (get-in o [:data :parent-object-id])))] id)))

(defn- shown-view
  "Sections, and frames at the top level. Original: d1c."
  [{:keys [root-view-ids]} v]
  (when (or (= :section (:view-type v)) (contains? root-view-ids (:view-id v))) v))

(flow/reg-sub ::filter-view-deps
              ;; Original: e1c.
              (fn [children _] {:root-view-ids (root-object-ids children)})
              (fn [file-id] [:items.state/parent-children file-id]))

(flow/reg-sub ::views
              ;; Original: g1c.
              (fn [{:keys [objects filter-view-deps]} _]
                (keep #(shown-view filter-view-deps %)
                      (sort-views (keep view (filter #(= :object (:item-type %)) (vals objects))))))
              ;; (The views are the frames: the board's frames alone, not its every object.)
              (fn [{:keys [file-id]}] {:objects [:items.state/children-of-kind file-id :object :frame]
                                      :filter-view-deps [::filter-view-deps file-id]}))

(flow/reg-sub ::view
              ;; Original: h1c.
              (fn [{:keys [object filter-view-deps]} _ _] (some->> (some-> object view) (shown-view filter-view-deps)))
              (fn [{:keys [file-id]} id] {:object [:items.state/item id] :filter-view-deps [::filter-view-deps file-id]}))

(flow/reg-sub ::presentation
              ;; Original: k1c.
              (fn [data _] (::presentation data))
              (fn [vk] [::viewport-data/viewport-data vk]))

;; Registered here, beside the presentation it reads, as in the original.
(flow/reg-sub ::api/presenting? (fn [p _] (some? p)) (fn [vk] [::presentation vk]))

(flow/reg-sub ::slides (fn [views _] (vec (remove :skip? views))) (fn [vk] [::views vk]))
(flow/reg-sub ::slide-ids (fn [slides _] (map :view-id slides)) (fn [vk] [::slides vk]))
(flow/reg-sub ::slide-count (fn [slides _] (count slides)) (fn [vk] [::slides vk]))
(flow/reg-sub ::can-present? (fn [n _] (pos? n)) (fn [vk] [::slide-count vk]))

(flow/reg-sub ::current-slide-id
              ;; Original: u1c.
              (fn [{:keys [presentation presenting? slide-ids]} _]
                (when presenting? (or (:slide-id presentation) (first slide-ids))))
              (fn [vk] {:presentation [::presentation vk] :presenting? [::api/presenting? vk]
                        :slide-ids [::slide-ids vk]}))

(flow/reg-sub ::current-slide-id? (fn [current _ id] (= id current)) (fn [vk _] [::current-slide-id vk]))

(flow/reg-sub ::current-slide-number
              ;; Original: x1c.
              (fn [{:keys [current-slide-id slide-ids]} _]
                (inc (or (first (keep-indexed #(when (= %2 current-slide-id) %1) slide-ids)) -1)))
              (fn [vk] {:current-slide-id [::current-slide-id vk] :slide-ids [::slide-ids vk]}))

(flow/reg-sub ::current-slide
              ;; Original: y1c.
              (fn [slide _] slide)
              (fn [vk] [:items.state/item [::current-slide-id vk]]))

(defn- descendants-of [children ids]
  (loop [found (set ids) frontier (set ids)]
    (let [next-ids (set (for [[id o] children
                              :when (and (contains? frontier (get-in o [:data :parent-object-id])) (not (found id)))]
                          id))]
      (if (empty? next-ids) found (recur (into found next-ids) next-ids)))))

(flow/reg-sub ::visible-object-ids
              ;; The objects shown while presenting: those touching the
              ;; current slide, with their children, but no sections.
              ;; Original: A1c.
              (fn [{:keys [presenting? current-slide children touching]} _]
                (when (and presenting? current-slide)
                  (set (remove #(section? (get children %)) (descendants-of children touching)))))
              (fn [{:keys [file-id] :as vk}]
                {:presenting? [::api/presenting? vk]
                 :current-slide [::current-slide vk]
                 :children [:items.state/parent-children file-id]
                 :touching [:board.object.state.bounds/objects-touching-rect file-id
                            [::slide-rect vk]]}))

(flow/reg-sub ::slide-rect (fn [slide _] (get-in slide [:data :rect])) (fn [vk] [::current-slide vk]))

(flow/reg-sub ::background-color
              ;; The current slide's color while presenting a filled slide.
              ;; Original: B1c.
              (fn [{:keys [presenting? current-slide mode theme]} _]
                (when (and presenting? (= :fill (get-in current-slide [:data :style :deco])))
                  (token/token->csscol :frame-bg (or (get-in current-slide [:data :style :color]) :default) theme mode)))
              (fn [{:keys [file-id] :as vk}]
                {:presenting? [::api/presenting? vk]
                 :current-slide [::current-slide vk]
                 :mode [:color-mode.state/effective-color-mode]
                 :theme [:theme.state/theme file-id]}))

;; ---------------------------------------------------------------------------
;; Events

(defn- update-presentation
  "Original: l1c."
  [db vk f & args]
  (viewport-data/update-viewport db vk update ::presentation #(apply f % args)))

(defn set-current-slide-id
  "Original: C1c."
  [db vk id]
  (update-presentation db vk assoc :slide-id id))

(defn navigate-to
  "Fits view `id` in the viewport; the primary viewport selects it unless
  presenting. Original: E1c."
  [db vk id]
  (let [r (:rect (flow/sub db ::view vk id))
        presenting? (flow/sub db ::api/presenting? vk)
        db (if r (viewport/zoom-to-rect db vk r :no-pad? false) db)]
    (if (:primary? vk)
      (selection/set-selected-object-ids db vk (when-not presenting? #{id}))
      db)))

(defn navigate-to-current-slide
  "Original: F1c."
  [db vk]
  (navigate-to db vk (flow/sub db ::current-slide-id vk)))

(defn go-to-first-slide
  "Original: G1c."
  [db vk]
  (navigate-to-current-slide (set-current-slide-id db vk (first (flow/sub db ::slide-ids vk))) vk))

(defn update-current-slide
  "Moves `delta` slides on, within the slides. Original: H1c."
  [db vk delta]
  (let [n (flow/sub db ::slide-count vk)
        ids (vec (flow/sub db ::slide-ids vk))
        k (min (max (+ (flow/sub db ::current-slide-number vk) delta) 1) n)]
    (navigate-to-current-slide (set-current-slide-id db vk (get ids (dec k))) vk)))

(defn start-presenting
  "Original: I1c."
  [db vk slide-id]
  (navigate-to-current-slide (set-current-slide-id db vk slide-id) vk))

(defn stop-presenting
  "Original: J1c."
  [db vk]
  (update-presentation db vk (constantly nil)))

(flow/reg-event ::set-current-slide-id set-current-slide-id)
(flow/reg-event ::navigate-to navigate-to)
(flow/reg-event ::navigate-to-current-slide navigate-to-current-slide)
(flow/reg-event ::go-to-first-slide go-to-first-slide)
(flow/reg-event ::update-current-slide update-current-slide)
(flow/reg-event ::start-presenting start-presenting)
(flow/reg-event ::stop-presenting stop-presenting)

;; ---------------------------------------------------------------------------
;; Full screen. Original: K1c, gAd, L1c with the screenfull module (N0c).

(defn- fullscreen-enabled? [] (boolean (.-fullscreenEnabled js/document)))

(defonce ^:private exit-callback (atom nil))

(defonce ^{:doc "Whether the page is in full screen. Original: D1c."} fullscreen? (r/atom false))

(defonce ^:private _fullscreen-listener
  ;; Leaving full screen otherwise than through exit-fullscreen runs the callback.
  (.addEventListener js/document "fullscreenchange"
                     (fn []
                       (reset! fullscreen? (some? (.-fullscreenElement js/document)))
                       (when-not (.-fullscreenElement js/document)
                         (when-let [f @exit-callback] (reset! exit-callback nil) (f))))))

(flow/reg-sub ::fullscreen-supported? (fn [_] (and (fullscreen-enabled?) (not platform/touch?))))

(defn enter-fullscreen!
  "Original: S0c."
  [& {:keys [element exit-callback]}]
  (if (fullscreen-enabled?)
    (do (reset! board.present.state/exit-callback exit-callback)
        (-> (or element js/document.documentElement) (.requestFullscreen) (.catch (fn [_] nil))))
    (js/console.warn "Trying to enter fullscreen mode while unsupported")))

(flow/reg-event ::enter-fullscreen (fn [db & opts] (apply enter-fullscreen! opts) db))

(defn exit-fullscreen!
  "Leaves full screen without running the exit callback. Original: T0c with
  :skip-callback?."
  []
  (cond
    (not (fullscreen-enabled?)) (js/console.warn "Trying to exit fullscreen mode while unsupported")
    (.-fullscreenElement js/document) (do (reset! exit-callback nil) (.exitFullscreen js/document))))

(flow/reg-event ::exit-fullscreen (fn [db] (exit-fullscreen!) db))

;; ---------------------------------------------------------------------------
;; While presenting, the board pans only, without grid, scrollbars or the
;; board's UI. Original: the cs registrations (main.js:446391-446402).

(flow/reg-multi-sub-input :board.viewport.pan.state/force-pan-mode? ::presenting? (fn [vk] [::api/presenting? vk]))
(flow/reg-multi-sub-input :board.grid.state/force-hide-grid? ::hide-in-presentation-mode (fn [vk] [::api/presenting? vk]))
(flow/reg-multi-sub-input :board.viewport.state/lock-board-ui? ::presenting? (fn [vk] [::api/presenting? vk]))
(flow/reg-multi-sub-input :board.viewport.scrollbar.api/hide-scrollbars? ::presenting? (fn [vk] [::api/presenting? vk]))

;; A presentation viewport (an embed) starts presenting. Original:
;; :board.present.state/on-init-viewport.
(hooks/add-hook :board.viewport.state/on-init-viewport ::on-init-viewport
                (fn [db vk] (if (:presentation? vk) (start-presenting db vk nil) db)))
