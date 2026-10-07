(ns board.viewport.state
  "The board viewport: zoom, stage offset, the measured on-screen rect, and
  conversions between window and board coordinates. Each viewport is keyed by
  a viewport key:

      {:file-id .. :viewport-id \"pane-3-<file-id>\" :embed? false
       :pane-id :pane-3 :primary? true :store-viewport? true}

  Its data lives in the board's working copy (board.viewport-data.state). A
  primary viewport remembers zoom and offset in the file's user item, so a
  board reopens where the user left it.
  Original: board.viewport.state (main.js:205424-212935, 444246-444707)."
  (:require [app.pane.layout.state]
            [board.actionbar.state]
            [board.contextbar.api]
            [board.toolbar.api]
            [items.state.select]
            [app.pane.state :as pane]
            [board.object.state]
            [board.object.state.bounds]
            [board.selection.state]
            [board.viewport-data.state :as data]
            [geom.rect :as rect]
            [items.state]
            [items.state.user-items :as user-items]
            [red.content-size]
            [red.hooks :as hooks]
            [reagent.core]
            [uni.flow :as flow]))

(def min-zoom 0.25)
(def max-zoom 64)

;; Zoom in/out steps through these levels.
(def zoom-levels [64 32 24 15 9 6 5 4 3 2.5 2 1.5 1.25 1 0.5 0.25])

(defn viewport-key
  "The key for viewport `viewport-id` of board `file-id`."
  [file-id viewport-id]
  {:file-id file-id :viewport-id viewport-id :embed? false})

(defn backup-viewport-key
  "The primary viewport of a board shown outside a pane."
  [file-id]
  (assoc (viewport-key file-id file-id) :primary? true :store-viewport? true))

(defn- embed? [vk] (:embed? vk))

(defn valid-zoom? [z] (and (number? z) (js/isFinite z) (pos? z)))

(defn clamp-zoom [z] (rect/round-to (rect/clamp z min-zoom max-zoom) 3))

(defn- update-data [db vk f & args] (apply data/update-viewport db vk f args))

;; ---------------------------------------------------------------------------
;; Basic subscriptions

(defn- vd [vk] [:board.viewport-data.state/viewport-data vk])

(flow/reg-sub ::zoom (fn [d _] (or (:zoom d) 1)) vd)
(flow/reg-sub ::measured-viewport-rect (fn [d _] (:viewport-rect d)) vd)
(flow/reg-sub ::viewport-rect-ready? (fn [d _] (and (some? (:viewport-rect d)) (:initialized? d))) vd)
(flow/reg-sub ::canvas-ready? (fn [d _] (:canvas-ready? d)) vd)
(flow/reg-sub ::stage-offset (fn [d _] (or (:stage-offset d) {:x 0 :y 0})) vd)
(flow/reg-sub ::pointer-over-canvas? (fn [d _] (:pointer-over-canvas? d)) vd)
(flow/reg-sub ::constrain-viewport-rect
              (fn [d vk] (or (:constrain-viewport-rect d) (when-not (:presentation? vk) (:bounds vk))))
              vd)

(flow/reg-sub ::viewport-rect
              (fn [{:keys [measured-viewport-rect viewport-size]} _]
                (or measured-viewport-rect (assoc viewport-size :x 0 :y 0)))
              (fn [vk] {:measured-viewport-rect [::measured-viewport-rect vk] :viewport-size [:red.content-size/viewport-size]}))

(flow/reg-sub ::viewport-size (fn [{:keys [width height]} _] {:width width :height height})
              (fn [vk] [::viewport-rect vk]))

(defn visible-rect
  "The board-space rect shown for a viewport of `size` at `offset`/`zoom`."
  [size offset zoom]
  {:x (:x offset) :y (:y offset) :width (* zoom (:width size)) :height (* zoom (:height size))})

(defn visible-canvas-rect [{:keys [viewport-size stage-offset zoom]} _vk & {:keys [padding]}]
  (visible-rect (if padding (rect/inset viewport-size padding) viewport-size) stage-offset zoom))

(flow/reg-sub ::visible-canvas-rect visible-canvas-rect
              (fn [vk & _] {:viewport-size [::viewport-size vk] :stage-offset [::stage-offset vk] :zoom [::zoom vk]}))
(flow/reg-sub ::visible-canvas-center (fn [r _] (rect/center r)) (fn [vk] [::visible-canvas-rect vk]))

(flow/reg-sub ::zoom-mode ::zoom-mode)
(flow/reg-event ::set-zoom-mode (fn [db mode] (assoc db ::zoom-mode mode)))

(flow/reg-sub ::center->offset
              (fn [visible _ center] {:x (- (:x center) (/ (:width visible) 2)) :y (- (:y center) (/ (:height visible) 2))})
              (fn [vk _] [::visible-canvas-rect vk]))

;; ---------------------------------------------------------------------------
;; Coordinates

(defn- view [vk] {:zoom [::zoom vk] :stage-offset [::stage-offset vk] :viewport-rect [::viewport-rect vk]})

(defn page-pos
  "The page point of a mouse or pointer event."
  [^js e]
  {:x (.-pageX e) :y (.-pageY e)})

(flow/reg-sub ::window->board-pos
              (fn [{:keys [zoom stage-offset viewport-rect]} _ {:keys [x y]} & {:keys [precise?]}]
                (let [r (if precise? identity js/Math.round)]
                  {:x (r (+ (* zoom (- x (:x viewport-rect))) (:x stage-offset)))
                   :y (r (+ (* zoom (- y (:y viewport-rect))) (:y stage-offset)))}))
              (fn [vk & _] (view vk)))

(defn event-board-pos
  "The board point of mouse or pointer event `e` in viewport `vk`; `:precise? true`
  keeps it unrounded."
  [vk ^js e & {:keys [precise?]}]
  (if precise?
    (flow/sub @flow/app-db ::window->board-pos vk (page-pos e) :precise? true)
    (flow/sub @flow/app-db ::window->board-pos vk (page-pos e))))

(flow/reg-sub ::board->window-pos
              (fn [{:keys [zoom stage-offset viewport-rect]} _ {:keys [x y]}]
                {:x (js/Math.round (+ (/ (- x (:x stage-offset)) zoom) (:x viewport-rect)))
                 :y (js/Math.round (+ (/ (- y (:y stage-offset)) zoom) (:y viewport-rect)))})
              (fn [vk & _] (view vk)))

(flow/reg-sub ::board->window-rect
              (fn [{:keys [pos zoom]} _ {:keys [width height] :as r}]
                (assoc r :x (:x pos) :y (:y pos) :width (js/Math.round (/ width zoom)) :height (js/Math.round (/ height zoom))))
              (fn [vk r] {:zoom [::zoom vk] :pos [::board->window-pos vk r]}))

(flow/reg-sub ::board->viewport-rect
              (fn [{:keys [offset zoom]} _ r] (rect/scale (rect/subtract-point r offset) (/ 1 zoom)))
              (fn [vk _] {:zoom [::zoom vk] :offset [::stage-offset vk]}))

(defonce ^{:doc "Last pointer position in window coordinates; reactive, so hover
  outlines follow the pointer. Original: wKc (:red.pointer/pointer-pos)."}
  pointer-window-pos (reagent.core/atom nil))
(flow/reg-sub ::pointer-window-pos (fn [_] @pointer-window-pos))
(flow/reg-sub ::pointer-pos (fn [pos _] pos) (fn [vk] [::window->board-pos vk [::pointer-window-pos]]))
(flow/reg-sub ::pointer-in-rect? (fn [pos _ r] (rect/contains-point? r pos)) (fn [vk _] [::pointer-pos vk]))

(defn set-pointer-over-canvas [db vk over?] (update-data db vk assoc :pointer-over-canvas? over?))
(flow/reg-event ::set-pointer-over-canvas set-pointer-over-canvas)

;; ---------------------------------------------------------------------------
;; Remembering the viewport per board

(defn- store!
  "For a primary viewport, records `value` at `path` in the board's user item."
  [db {:keys [file-id store-viewport?]} path value]
  (if store-viewport?
    (if-let [item (flow/sub db ::user-items/file-user-item file-id)]
      (user-items/assoc-in-user-item-data db item path value)
      db)
    db))

;; ---------------------------------------------------------------------------
;; Constraints (presentations and embeds limit panning to a rect)

(declare set-zoom center-rect zoom-to-initial-rect)

(flow/reg-sub ::object-ids-constraint-rect
              (fn [objects _ _ margin]
                (some-> (rect/bounding-rect (map #(get-in % [:data :rect]) (remove :deleted objects)))
                        (rect/outset {:left margin :top margin :right margin :bottom margin})))
              (fn [file-id ids & _] (into [] (map (fn [id] [:items.state/item file-id id])) ids)))

(defn- ensure-constraint [db vk]
  (if (and (embed? vk) (not (:presentation? vk)) (nil? (:bounds vk)) (nil? (:zoom-object-id vk)))
    (let [margin (:margin vk 20)
          ids (:constrain-object-ids vk)
          r (if ids
              (flow/sub db ::object-ids-constraint-rect (:file-id vk) ids margin)
              (flow/sub db :board.object.state.bounds/get-content-bounding-rect (:file-id vk) :margin margin))]
      (update-data db vk assoc :constrain-viewport-rect r))
    db))

(defn- constrain
  "Keeps the visible area inside the constraint rect (if any), centering
  whatever axis is smaller than it."
  [db vk & {:keys [reset-zoom?]}]
  (let [db (if-not (:constrain-viewport-rect (flow/sub db :board.viewport-data.state/viewport-data vk))
             (ensure-constraint db vk)
             db)]
    (if-let [bounds (flow/sub db ::constrain-viewport-rect vk)]
      (let [db (if reset-zoom? (center-rect (set-zoom db vk max-zoom) vk bounds) db)
            zoom (flow/sub db ::zoom vk)
            offset (flow/sub db ::stage-offset vk)
            size (flow/sub db ::viewport-size vk)
            fit (max (/ (:height bounds) (:height size)) (/ (:width bounds) (:width size)) 1)
            zoom' (clamp-zoom (min zoom fit))
            before (visible-rect size offset zoom)
            visible (merge before (select-keys (visible-rect size offset zoom') [:width :height]))
            narrow? (< (:width visible) (:width bounds))
            short? (< (:height visible) (:height bounds))
            align (fn [v axis]
                    (let [[pos len] (if (= axis :x) [:x :width] [:y :height])]
                      (assoc v pos (+ (pos bounds) (/ (- (len bounds) (len v)) 2)))))
            keep-inside (fn [v axis]
                          (let [[pos len] (if (= axis :x) [:x :width] [:y :height])]
                            (assoc v pos (rect/clamp (pos v) (pos bounds) (- (+ (pos bounds) (len bounds)) (len v))))))
            v (if narrow? (keep-inside visible :x) (align visible :x))
            v (if short? (keep-inside v :y) (align v :y))]
        (update-data db vk merge {:zoom zoom' :stage-offset (rect/round-point (select-keys v [:x :y]))}))
      db)))

;; ---------------------------------------------------------------------------
;; Zoom and offset

(declare stop-animation-unless-animating)

(defn- after-change [db vk]
  (-> (stop-animation-unless-animating db vk)
      (hooks/apply-hooks ::on-update-visible-rect vk)))

(defn set-zoom [db vk zoom]
  (if (valid-zoom? zoom)
    (-> (store! db vk [:zoom] zoom)
        (update-data vk assoc :zoom zoom)
        (after-change vk))
    (do (js/console.error "set-zoom: invalid zoom" zoom) db)))

(flow/reg-event ::set-zoom set-zoom)

(defn set-offset [db vk offset]
  (if (rect/point? offset)
    (-> (store! db vk [:offset] offset)
        (update-data vk assoc :stage-offset offset)
        (constrain vk)
        (after-change vk))
    (do (js/console.error "set-offset: invalid offset" offset) db)))

(flow/reg-event ::set-offset set-offset)

(defn update-offset [db vk delta]
  (let [{:keys [x y]} (flow/sub db ::stage-offset vk)]
    (set-offset db vk {:x (+ (or x 0) (:x delta)) :y (+ (or y 0) (:y delta))})))

(flow/reg-event ::update-offset update-offset)

(defn update-zoom
  "Zooms to `zoom` keeping board point `pos` (default: the visible center) fixed."
  ([db vk zoom] (update-zoom db vk zoom (flow/sub db ::visible-canvas-center vk)))
  ([db vk zoom pos]
   (if (and (valid-zoom? zoom) (rect/point? pos))
     (let [zoom (clamp-zoom zoom)
           before (flow/sub db ::zoom vk)
           offset (flow/sub db ::stage-offset vk)
           offset' {:x (- (:x pos) (* (/ (- (:x pos) (:x offset)) before) zoom))
                    :y (- (:y pos) (* (/ (- (:y pos) (:y offset)) before) zoom))}]
       (if (rect/point? offset')
         (-> (store! db vk [:offset] offset')
             (update-data vk assoc :stage-offset offset')
             (set-zoom vk zoom)
             (constrain vk))
         (do (js/console.error "update-zoom: invalid offset" offset') db)))
     (do (js/console.warn "update-zoom: invalid zoom or pos" zoom pos) db))))

(flow/reg-event ::update-zoom update-zoom)

(defn- next-zoom-in [zoom] (or (first (filter #(< % zoom) zoom-levels)) (last zoom-levels)))
(defn- next-zoom-out [zoom] (or (first (filter #(> % zoom) (reverse zoom-levels))) (first zoom-levels)))

;; zoom-levels runs from high to low; "zoom in" here means a smaller zoom
;; value, since zoom is board units per screen pixel.
(defn zoom-in
  ([db vk] (zoom-in db vk (flow/sub db ::visible-canvas-center vk)))
  ([db vk pos] (update-zoom db vk (next-zoom-in (flow/sub db ::zoom vk)) pos)))

(defn zoom-out
  ([db vk] (zoom-out db vk (flow/sub db ::visible-canvas-center vk)))
  ([db vk pos] (update-zoom db vk (next-zoom-out (flow/sub db ::zoom vk)) pos)))

(defn reset-zoom
  ([db vk] (reset-zoom db vk (flow/sub db ::visible-canvas-center vk)))
  ([db vk pos] (update-zoom db vk 1 pos)))

(flow/reg-event ::zoom-in zoom-in)
(flow/reg-event ::zoom-out zoom-out)
(flow/reg-event ::reset-zoom reset-zoom)

;; ---------------------------------------------------------------------------
;; Fitting rects

(flow/reg-sub ::viewport-padding
              (fn [{:keys [show-actionbar? show-contextbar? show-toolbar?]} _]
                {:top (if show-contextbar? 80 20) :right 20 :bottom (if show-actionbar? 80 20) :left (if show-toolbar? 100 20)})
              (fn [vk]
                (when-not (embed? vk)
                  {:show-contextbar? [:board.contextbar.api/show-contextbar? vk]
                   :show-actionbar? [:board.actionbar.state/show-actionbar? vk]
                   :show-toolbar? [:board.toolbar.api/show-toolbar? vk]})))

(flow/reg-sub ::padded-viewport-rect (fn [{:keys [padding rect]} _] (rect/inset rect padding))
              (fn [vk] {:padding [::viewport-padding vk] :rect [::viewport-rect vk]}))

(defn fit-rect
  "Zoom and offset showing board rect `r` within `visible`, centered."
  [r visible zoom & {:keys [zoom-constraints]}]
  (let [w (/ (:width visible) zoom)
        h (/ (:height visible) zoom)
        hi (min (or (:min-zoom zoom-constraints) max-zoom) max-zoom)
        lo (max (or (:max-zoom zoom-constraints) min-zoom) min-zoom)
        z (min (max (/ (:height r) h) (/ (:width r) w) lo) hi)]
    {:zoom z
     :offset {:x (- (:x r) (/ (- (* z w) (:width r)) 2))
              :y (- (:y r) (/ (- (* z h) (:height r)) 2))}}))

(defn- fit-in-viewport [db vk r & {:keys [no-pad? zoom-constraints]}]
  (let [padding (when-not no-pad? (flow/sub db ::viewport-padding vk))
        visible (flow/sub db ::visible-canvas-rect vk :padding padding)
        {:keys [zoom offset]} (fit-rect r visible (flow/sub db ::zoom vk) :zoom-constraints zoom-constraints)]
    {:zoom zoom
     :offset (if padding
               (rect/subtract-point offset {:x (* zoom (:left padding)) :y (* zoom (:top padding))})
               offset)}))

(defn zoom-to-rect [db vk r & {:keys [no-pad? reset-zoom? following?]}]
  (let [{:keys [zoom offset]} (fit-in-viewport db vk r :no-pad? no-pad?)]
    (-> (set-zoom db vk zoom)
        (set-offset vk offset)
        (constrain vk :reset-zoom? reset-zoom?))))

(flow/reg-event ::zoom-to-rect zoom-to-rect)

(defn zoom-to-content [db {:keys [file-id] :as vk}]
  (if (empty? (flow/sub db :board.object.state/ordered-object-ids file-id))
    (-> (set-zoom db vk 1) (set-offset vk {:x 0 :y 0}))
    (zoom-to-rect db vk (flow/sub db :board.object.state.bounds/get-content-bounding-rect file-id))))

(flow/reg-event ::zoom-to-content zoom-to-content)

(declare center-rect)

(defn zoom-to-object-ids
  "Fits objects `ids` in view. Original: F0c (without :animate?)."
  [db {:keys [file-id] :as vk} ids]
  (let [rects (keep #(get-in db [:items file-id :woc :items % :data :rect]) ids)]
    (if (seq rects)
      (zoom-to-rect db vk (rect/bounding-rect rects))
      db)))

(flow/reg-event ::zoom-to-object-ids zoom-to-object-ids)

;; Registered here, as the selection doesn't depend on the viewport.
(flow/reg-event :board.selection.state/reset-zoom
                ;; Original: I0c: 100%, centred on the selection if any.
                (fn [db vk]
                  (let [ids (flow/sub db :board.selection.state/selected-object-ids vk)
                        r (rect/bounding-rect (keep #(get-in db [:items (:file-id vk) :woc :items % :data :rect]) ids))
                        db (reset-zoom db vk)]
                    (if r (center-rect db vk r) db))))

(flow/reg-event :board.selection.state/zoom-to-selection
                ;; Original: G0c.
                (fn [db vk]
                  (let [ids (seq (flow/sub db :board.selection.state/selected-object-ids vk))]
                    (if ids (zoom-to-object-ids db vk ids) (zoom-to-content db vk)))))

(defn center-rect [db vk r]
  (set-offset db vk (flow/sub db ::center->offset vk (rect/center r))))

(flow/reg-event ::center-rect center-rect)

(declare animate)

(defn scroll-rect-into-view
  "Pans (no zoom change) so board rect `r` plus a margin is visible."
  [db vk r & {:keys [extra-margin animate?]}]
  (let [zoom (flow/sub db ::zoom vk)
        r (-> r (update :x - (* zoom 90)) (update :width + (* zoom 120))
              (update :y - (* zoom 60)) (update :height + (* zoom 140)))
        r (if extra-margin
            (rect/outset r (into {} (map (fn [[k v]] [k (* v zoom)])) extra-margin))
            r)
        visible (flow/sub db ::visible-canvas-rect vk)
        axis (fn [lo hi len]
               (cond (< (lo r) (lo visible)) (lo r)
                     (> (hi r) (hi visible)) (min (- (hi r) (len visible)) (lo r))
                     :else (lo visible)))
        offset {:x (axis rect/left rect/right :width) :y (axis rect/top rect/bottom :height)}]
    (cond
      (rect/contains-rect? r visible) db
      animate? (animate db vk {:offset offset})
      :else (set-offset db vk offset))))

(flow/reg-event ::scroll-rect-into-view scroll-rect-into-view)

(defn scroll-object-into-view [db vk object & {:keys [text-rect? extra-margin animate?]}]
  (scroll-rect-into-view db vk (or (when text-rect? (get-in object [:data :text-rect])) (get-in object [:data :rect]))
                         :extra-margin extra-margin :animate? animate?))

(flow/reg-event ::scroll-object-into-view scroll-object-into-view)

;; Registered here, as the selection doesn't depend on the viewport.
(defn scroll-selected-objects-into-view
  "Pans so the selected objects are in view. Original: E0c."
  [db vk]
  (if-let [r (flow/sub db :board.selection.state/selected-objects-bounds vk)]
    (scroll-rect-into-view db vk r)
    db))

(flow/reg-event :board.selection.state/scroll-selected-objects-into-view scroll-selected-objects-into-view)

;; ---------------------------------------------------------------------------
;; Animation (original red.animation: ease-in-out cubic by default)

(defn ease-in-out [t] (* t t (- 3 t t)))
(defn- lerp [from to t] (+ to (* (- from to) t)))

(defn- interpolate [from to t]
  {:offset {:x (lerp (get-in from [:offset :x]) (get-in to [:offset :x]) t)
            :y (lerp (get-in from [:offset :y]) (get-in to [:offset :y]) t)}
   :zoom (lerp (:zoom from) (:zoom to) t)})

(declare animation-tick)

(defn animate [db vk {:keys [offset center zoom duration timing-fn]}]
  (let [start {:offset (flow/sub db ::stage-offset vk) :zoom (flow/sub db ::zoom vk)}
        end {:offset (or offset (when center (flow/sub db ::center->offset vk center)) (:offset start))
             :zoom (or zoom (:zoom start))}]
    (-> (update-data db vk assoc :animation {:start-val start :end-val end :start-time (js/performance.now)
                                             :duration (or duration 100) :timing-fn (or timing-fn ease-in-out)})
        (flow/dispatch-next ::animation-tick vk :quiet))))

(flow/reg-event ::animate animate)

(defn animate-by [db vk {:keys [offset] :as opts}]
  (let [origin (flow/sub db ::stage-offset vk)
        zoom (flow/sub db ::zoom vk)]
    (animate db vk (assoc opts :offset (rect/round-point (rect/translate (rect/scale offset zoom) origin))))))

(flow/reg-event ::animate-by animate-by)

(defn animate-zoom-to-rect [db vk r & {:keys [no-pad? zoom-constraints]}]
  (let [{:keys [zoom offset]} (fit-in-viewport db vk r :no-pad? no-pad? :zoom-constraints zoom-constraints)]
    (animate db vk {:offset offset :zoom zoom :duration 300})))

(flow/reg-event ::animate-zoom-to-rect animate-zoom-to-rect)

(defn stop-animation [db vk] (update-data db vk dissoc :animation))
(flow/reg-event ::stop-animation stop-animation)

(def ^:private ^:dynamic *animating?* false)

(defn- stop-animation-unless-animating [db vk]
  (if *animating?* db (stop-animation db vk)))

(defn animation-tick [db vk]
  (if-let [{:keys [start-val end-val start-time duration timing-fn]}
           (:animation (flow/sub db :board.viewport-data.state/viewport-data vk))]
    (let [now (js/performance.now)
          done? (>= (- now start-time) duration)
          {:keys [offset zoom]} (if done? end-val (interpolate start-val end-val (timing-fn (/ (- now start-time) duration))))
          db (binding [*animating?* true] (-> (set-offset db vk offset) (set-zoom vk zoom)))]
      (if done?
        (stop-animation db vk)
        (flow/dispatch-next db ::animation-tick vk :quiet)))
    db))

(flow/reg-event ::animation-tick animation-tick)

;; ---------------------------------------------------------------------------
;; Measuring and initializing

(defn refresh-viewport-rect
  "Measures the canvas container; a size change refits constrained viewports
  and, for embeds zoomed to an object, re-zooms to it."
  [db vk]
  (let [before (flow/sub db ::measured-viewport-rect vk)
        measured (when-let [el (js/document.getElementById (str "canvas-container-" (:viewport-id vk)))]
                   (let [r (.getBoundingClientRect el)]
                     {:x (rect/round-to (+ (.-left r) js/window.scrollX) 2) :y (rect/round-to (+ (.-top r) js/window.scrollY) 2)
                      :width (.-width r) :height (.-height r)}))]
    (if (and (rect/rect? measured) (pos? (:width measured)) (pos? (:height measured)))
      (let [resized? (or (not= (:width measured) (:width before)) (not= (:height measured) (:height before)))
            db (cond-> db
                 (not= before measured) (update-data vk assoc :viewport-rect measured)
                 resized? (constrain vk :reset-zoom? true))]
        (if (and before resized? (embed? vk) (:zoom-object-id vk))
          (zoom-to-initial-rect db vk)
          db))
      db)))

(flow/reg-event ::refresh-viewport-rect refresh-viewport-rect)
(flow/reg-event ::set-canvas-ready (fn [db vk ready?] (update-data db vk assoc :canvas-ready? ready?)))

(defn- objects-rect [db {:keys [file-id]} ids]
  (when-let [ids (seq ids)]
    (rect/bounding-rect (map #(get-in (flow/sub db :items.state/item file-id %) [:data :rect]) ids))))

(defn- clear-initial-zoom-object
  "Original: TAc with nil."
  [db file-id]
  (update-in db [:items file-id :woc] dissoc :board.object.state/initial-zoom-object))

(defn check-to-zoom-to-object
  "Zooms to the object the board was opened at, if it has one not yet used.
  Original: :board.viewport.state/check-to-zoom-to-object (XLc)."
  [db {:keys [file-id] :as vk}]
  (let [object-id (flow/sub db :board.object.state/initial-zoom-object file-id)
        r (when object-id (objects-rect db vk [object-id]))]
    (if r
      (-> (zoom-to-rect db vk r :reset-zoom? true)
          (clear-initial-zoom-object file-id))
      db)))

(flow/reg-event ::check-to-zoom-to-object check-to-zoom-to-object)

(defn set-linked-view
  "The view rect a link to a board position opens board `file-id` at, nil for none."
  [db file-id view]
  (assoc-in db [:items file-id :woc ::linked-view] view))

(defn zoom-to-initial-rect
  "Where a board opens: an object it was opened at, a given initial rect, the
  remembered zoom and offset, or else fitted to its content (zoom 1-10)."
  [db {:keys [file-id store-viewport?] :as vk}]
  (let [object-id (or (flow/sub db :board.object.state/initial-zoom-object file-id) (:zoom-object-id vk))
        object-rect (objects-rect db vk [object-id])
        ;; The view a link to a board position names (items.url).
        linked-view (get-in db [:items file-id :woc ::linked-view])
        r (or object-rect linked-view (:initial-rect vk) (flow/sub db ::constrain-viewport-rect vk))
        stored (when store-viewport? (:data (flow/sub db ::user-items/file-user-item file-id)))
        db (if r (zoom-to-rect db vk r :no-pad? (not object-rect) :reset-zoom? true) db)
        ;; The object is used up. (The original also drops :object-id from the
        ;; root view args, Ieb; the route here keeps no such args.)
        db (if object-rect (clear-initial-zoom-object db file-id) db)
        db (if linked-view (update-in db [:items file-id :woc] dissoc ::linked-view) db)
        db (if r
             db
             (let [{:keys [zoom offset]} stored]
               (if (and (valid-zoom? zoom) (rect/point? offset))
                 (-> (set-zoom db vk zoom) (set-offset vk offset))
                 (let [db (zoom-to-content db vk)
                       z (flow/sub db ::zoom vk)
                       clamped (rect/clamp z 1 10)]
                   (if (not= clamped z) (update-zoom db vk clamped) db)))))]
    db))

(flow/reg-event ::zoom-to-initial-rect zoom-to-initial-rect)

(defn init-viewport [db vk]
  (-> (refresh-viewport-rect db vk)
      (zoom-to-initial-rect vk)
      (hooks/apply-hooks ::on-init-viewport vk)
      (update-data vk assoc :initialized? true)))

(flow/reg-event ::init-viewport init-viewport)

(defn register-viewport [db vk]
  (-> (update-data db vk assoc :viewport-key vk)
      (update ::all-viewport-keys (fnil conj #{}) vk)))

(defn unregister-viewport [db {:keys [file-id viewport-id] :as vk}]
  (-> (update-in db [:items file-id :woc :viewports] dissoc viewport-id)
      (update ::all-viewport-keys disj vk)))

(flow/reg-event ::register-viewport register-viewport)
(flow/reg-event ::unregister-viewport unregister-viewport)

(defn refit-constrained-viewport [db vk r]
  (let [db (update-data db vk assoc :constrain-viewport-rect r)]
    (if (:initialized? (flow/sub db :board.viewport-data.state/viewport-data vk))
      (constrain db vk :reset-zoom? true)
      db)))

(flow/reg-event ::refit-constrained-viewport refit-constrained-viewport)

(flow/reg-sub ::all-viewport-keys (fn [db] (set (::all-viewport-keys db))))
(flow/reg-sub ::viewport-key-for-pane-id (fn [state _] (::viewport state)) (fn [pane-id] [::pane/pane-state pane-id]))
(flow/reg-sub ::backup-file-viewport-key backup-viewport-key [:items.state.select/item-id])
(flow/reg-sub ::focused-pane-viewport-key
              (fn [{:keys [pane-id viewport-key selected-file-viewport-key]}] (if pane-id viewport-key selected-file-viewport-key))
              {:pane-id [:app.pane.layout.state/active-pane-id]
               :viewport-key [::viewport-key-for-pane-id [:app.pane.layout.state/active-pane-id]]
               :selected-file-viewport-key [::backup-file-viewport-key]})
(flow/reg-sub ::focused-pane-viewport-key? (fn [focused vk] (when-let [p (:pane-id vk)] (= p (:pane-id focused))))
              [::focused-pane-viewport-key])

;; ---------------------------------------------------------------------------
;; Permissions and panning limits

;; True while any contributing module locks the board UI (e.g. presenting).
(flow/reg-multi-sub ::lock-board-ui? (fn [inputs] (boolean (some identity (vals inputs)))))

(flow/reg-sub ::allowed-pan-directions
              (fn [{:keys [constrain-viewport-rect visible-canvas-rect]} _]
                (if (nil? constrain-viewport-rect)
                  {:left true :right true :up true :down true}
                  (let [c constrain-viewport-rect v visible-canvas-rect r js/Math.round]
                    {:left (< (r (rect/left c)) (r (rect/left v))) :right (> (r (rect/right c)) (r (rect/right v)))
                     :up (< (r (rect/top c)) (r (rect/top v))) :down (> (r (rect/bottom c)) (r (rect/bottom v)))})))
              (fn [vk] {:constrain-viewport-rect [::constrain-viewport-rect vk] :visible-canvas-rect [::visible-canvas-rect vk]}))

(flow/reg-sub ::can-pan?
              (fn [{:keys [viewport-size zoom constrain-viewport-rect lock-board-ui?]} _]
                (and (not lock-board-ui?)
                     (or (nil? constrain-viewport-rect)
                         (< (js/Math.ceil (* (:width viewport-size) zoom)) (:width constrain-viewport-rect))
                         (< (js/Math.ceil (* (:height viewport-size) zoom)) (:height constrain-viewport-rect)))))
              (fn [vk] {:viewport-size [::viewport-size vk] :zoom [::zoom vk] :lock-board-ui? [::lock-board-ui? vk]
                        :constrain-viewport-rect [::constrain-viewport-rect vk]}))

(flow/reg-sub ::can-zoom-in? (fn [{:keys [zoom lock-board-ui?]} _] (and (not lock-board-ui?) (< min-zoom zoom)))
              (fn [vk] {:zoom [::zoom vk] :lock-board-ui? [::lock-board-ui? vk]}))

(flow/reg-sub ::can-zoom-out?
              (fn [{:keys [zoom can-pan? lock-board-ui?]} _] (and (not lock-board-ui?) (or (< zoom 1) (and can-pan? (< zoom max-zoom)))))
              (fn [vk] {:zoom [::zoom vk] :lock-board-ui? [::lock-board-ui? vk] :can-pan? [::can-pan? vk]}))

;; ---------------------------------------------------------------------------
;; Opening a board gives its pane a primary viewport

(hooks/add-hook :app.pane.state/did-open-item-in-pane-hook ::did-open-board
                (fn [db pane-id item {:keys [viewport-rect]}]
                  (if (and (= :file (:item-type item)) (= :board (get-in item [:data :file-type])))
                    (let [vk (-> (viewport-key (:item-id item) (str (name pane-id) "-" (:item-id item)))
                                 (assoc :pane-id pane-id :store-viewport? true :primary? true :initial-rect viewport-rect))]
                      (pane/update-pane-state db pane-id assoc ::viewport vk))
                    db)))

;; ---------------------------------------------------------------------------
;; Objects in view

(defn recalc-no-objects-in-view
  "Records whether any object touches the visible rect. Original: dLc."
  [db {:keys [file-id] :as vk}]
  (let [r (flow/sub db ::visible-canvas-rect vk)]
    (if (rect/rect? r)
      (data/update-viewport db vk assoc :no-objects-in-view?
                                     (empty? (flow/sub db :board.object.state.bounds/objects-touching-rect file-id r)))
      (do (js/console.warn "recalc-no-objects-in-view: invalid visible rect" (clj->js r)) db))))

(flow/reg-event ::recalc-no-objects-in-view recalc-no-objects-in-view)

;; Reading it schedules a recalculation. Original: fLc.
(flow/reg-sub ::no-objects-in-view?
              (fn [data vk]
                (flow/debounce-dispatch! 500 ::recalc-no-objects-in-view vk)
                (:no-objects-in-view? data))
              (fn [vk] [:board.viewport-data.state/viewport-data vk]))
