(ns board.sequence-diagram.compound
  "A sequence diagram object (:sequence-diagram): its participants (drawn as
  actors) and events (drawn as connectors between their lifelines) laid out
  by board.sequence-diagram.layout, rendered into one gfx. The object keeps
  only its :diagram (board.sequence-diagram.diagram); its :positions (where
  each part is, relative to the object's top left) and :gfx are what
  rendering makes of it.
  Original: the :sequence-diagram methods of board.compound.render
  (cCi, fCi; main.js:499309-499600) and A4f, O3f, W3f, t4f, c7e
  (main.js:268716-269200), which render the parts as the objects they would
  be on their own (actors, connectors) and move them into place."
  (:require [board.connector.model :as connector]
            [board.object.render :as render]
            [board.sequence-diagram.actor :as actor]
            [board.sequence-diagram.diagram :as diagram]
            [board.sequence-diagram.drag :as drag]
            [board.sequence-diagram.layout :as layout]
            [board.sequence-diagram.model :as model]
            [board.text.layout :as text-layout]
            [clojure.string :as str]
            [geom.rect :as rect]
            [uni.core.str-index :as str-index]))

(def ^:private label-font-size
  "The size a connector's label is set at. Original: the connector's text."
  18)

(def ^:private line-height
  "The line height of an event's text size (:m). Original: qxb."
  24)

(def max-label-width
  "A label wider than this many pixels is broken into lines. Original: c7e."
  320)

(defn object-rect [object] (get-in object [:data :rect]))

;; ---------------------------------------------------------------------------
;; The parts as objects. Original: A4f, t4f.

(defn actor-object
  "Participant `p` as the actor it is drawn as, alone at the origin. Original:
  A4f's participants (N_f with the participant's content, color and deco)."
  [parent-id {:keys [identifier content style type]}]
  {:item-id identifier :parent-id parent-id :item-type :object
   :data (cond-> {:object-type :sd-actor
                  :style (cond-> {:deco :outline :color (or (:color style) :whimsy-blue)}
                           (:deco style) (assoc :deco (:deco style)))
                  :rect {:x 0 :y 0 :width model/default-width}
                  :stem-height model/default-stem-height
                  :content content}
           (get-in style [:font-size]) (assoc-in [:style :font-size] (:font-size style))
           ;; A type's icon, drawn filled (K8e: ZSa and sxb with :fill).
           (diagram/type-icons type) (-> (assoc :icon-name (diagram/type-icons type))
                                         (assoc-in [:style :icon-deco] :fill)))})

(defn connector-object
  "Event `e` as the connector it is drawn as, between actors `from-id` and
  `to-id`. Original: t4f."
  [parent-id {:keys [identifier from to content style]}]
  (let [{:keys [head tail deco bg-deco color]} style]
    {:item-id identifier :parent-id parent-id :item-type :object
     :data (cond-> {:object-type :connector :connector-type :elbow
                    :from-id from :to-id to :from-object-type :sd-actor :to-object-type :sd-actor
                    :to-endpoint (or head :arrow)
                    :style (cond-> {:color (or color (:color diagram/default-event-style))
                                    :bg-deco (or bg-deco (:bg-deco diagram/default-event-style))}
                             (= deco :dashes) (assoc :deco :dashes))
                    :points [] :text-rect nil :content content :v 91 :hitboxes nil :ref-item-deps nil}
             tail (assoc :from-endpoint tail))}))

(defn- text-rect [object] (get-in object [:data :text-rect]))

(defn- wrap-label
  "A connector whose label is wider than 320px with its text broken into
  paragraphs of at most that width (the original's c7e: a third narrower
  when it is less than half as wide again), rendered again by `render-fn`."
  [connector render-fn]
  (let [w (:width (text-rect connector))
        ratio (when w (/ w max-label-width))]
    (if (and ratio (> ratio 1) (render/has-text? connector))
      (let [width (if (< ratio 1.5) (/ w 1.5) max-label-width)
            text (render/text-of connector)
            lines (mapcat #(map :text (text-layout/break-lines % label-font-size width)) (str/split text #"\n"))
            content (second (reduce (fn [[prev out] line]
                                      (let [idx (str-index/key-between prev nil)]
                                        [idx (assoc out (random-uuid) {:tag :p :idx idx :content (if (seq line) [line] [])})]))
                                    [nil {}] lines))]
        (render-fn (assoc-in connector [:data :content] content)))
      connector)))

(defn- free-connector
  "Event `e` rendered on its own, for the size its label takes. Original: O3f."
  [parent-id e theme]
  (let [render-free (fn [c] (connector/route (update c :data assoc :from-pos {:x 0 :y 0} :to-pos {:x 400 :y 0})
                                             nil nil theme nil))]
    (wrap-label (render-free (connector-object parent-id e)) render-free)))

;; ---------------------------------------------------------------------------
;; Rendering

(defn- with-editing-content
  "While one of the parts is edited, the object's :content is what is being
  typed: it is that part's content. The part is left out of the drawing (the
  editor shows its text). See board.sequence-diagram.state/prepare-for-editing."
  [object]
  (let [{:keys [sub-object-type identifier]} (get-in object [:data :editing])
        content (get-in object [:data :content])]
    (if (and identifier content)
      (assoc-in object (case sub-object-type
                         :participant [:data :diagram :participants identifier :content]
                         [:data :diagram :events identifier :content])
                content)
      object)))

(defn without-text
  "`gfx` without its text: the groups of text lines are left empty."
  [gfx]
  (cond (and (vector? gfx) (= :g.content (first gfx))) [:g]
        (vector? gfx) (mapv without-text gfx)
        :else gfx))

(defn- translate [r {dx :x dy :y}] (when r (assoc r :x (+ (:x r) dx) :y (+ (:y r) dy))))

(defn- with-dragged-event
  "`lay` with the dragged event drawn where the pointer has taken it: its
  line `dy` below the participants' tops, as far as it can go. Original:
  iFh's :event case."
  [lay original-lay {:keys [id pointer start]}]
  (let [{:keys [dy to-dy rect]} (get-in lay [:events id])
        orig-dy (get-in original-lay [:events id :dy])]
    (if (and dy orig-dy)
      (let [others (map :dy (vals (:events lay)))
            stems (map :stem-height (vals (:participants lay)))
            span (- to-dy dy)
            dy' (drag/event-dy orig-dy (- (:y pointer) (:y start)) (apply min others) (- (apply max stems) 12 span))
            moved (- dy' dy)]
        (-> lay
            (assoc-in [:events id :dy] dy')
            (assoc-in [:events id :to-dy] (+ to-dy moved))
            (update-in [:events id :rect :y] + moved)))
      lay)))

(defn build
  "The parts of `object` laid out and rendered where they go on the board:
  {:actors {id actor-object}, :connectors {id connector-object}, :layout,
  :rect (the object's new rect), :shift, :dys (id of participant -> heights
  its lifeline is met at)}. Original: P8e's layout with the drawing of cCi.
  While a part is dragged (the object's :drag, see board.sequence-diagram.drag)
  the parts are laid out as they will be once it is dropped, and it is drawn
  where the pointer is (VBi)."
  [object {:keys [theme] :as _ctx}]
  (let [parent (:parent-id object)
        editing (get-in object [:data :editing])
        drag (get-in object [:data :drag])
        object0 object
        object (cond-> object drag (drag/after-drag drag))
        ps (diagram/participants object)
        es (diagram/events object)
        render-ctx {:theme theme}
        ;; The parts alone, for their sizes.
        alone (into {} (map (fn [p] [(:identifier p) (render/render-object (actor-object parent p) render-ctx)])) ps)
        frees (into {} (map (fn [e] [(:identifier e) (free-connector parent e theme)])) es)
        lay-sizes {:participants (into {} (map (fn [[id a]] [id (select-keys (object-rect a) [:width :height])])) alone)
                   :events (into {} (keep (fn [[id c]] (when-let [t (text-rect c)] [id (select-keys t [:width :height])]))) frees)
                   :line-height line-height}
        lay (layout/lay-out object lay-sizes)
        lay (cond-> lay
              (= :event (:type drag)) (with-dragged-event (layout/lay-out object0 lay-sizes) drag))
        origin (:rect lay)
        old-rect (or (object-rect object) {})
        rx (or (:x old-rect) 0)
        ry (or (:y old-rect) 0)
        shift {:x (- rx (:x origin)) :y (- ry (:y origin))}
        height (max (:height origin) (or (:height old-rect) 0))
        extra (- height (:height origin))
        ;; A dragged participant is drawn at the pointer, between the first and last.
        centers (map #(drag/center-x (translate (get-in lay [:participants (:identifier %) :rect]) shift)) ps)
        drag-dx (when (and (= :participant (:type drag)) (seq centers))
                  (- (drag/participant-center (:x (:pointer drag)) centers)
                     (drag/center-x (translate (get-in lay [:participants (:id drag) :rect]) shift))))
        actors (into {}
                     (map (fn [{:keys [identifier]}]
                            (let [{:keys [rect stem-height]} (get-in lay [:participants identifier])
                                  r (cond-> (translate rect shift)
                                      (and drag-dx (= identifier (:id drag))) (update :x + drag-dx))
                                  a (-> (get alone identifier)
                                        (assoc-in [:data :rect] r)
                                        (assoc-in [:data :stem-height] (+ stem-height extra)))]
                              [identifier (render/render-object a render-ctx)])))
                     ps)
        lookup #(get actors %)
        dys (reduce (fn [m {:keys [identifier from to]}]
                      (let [{:keys [dy to-dy]} (get-in lay [:events identifier])]
                        (-> m (update from (fnil conj []) dy) (update to (fnil conj []) to-dy))))
                    {} es)
        connectors (into {}
                         (map (fn [{:keys [identifier from] :as e}]
                                (let [{:keys [dy to-dy loop?]} (get-in lay [:events identifier])
                                      c (connector-object parent e)
                                      c (cond-> (-> c
                                                    (assoc-in [:data :from-rel] {:rx 0.5 :dy dy :a :x :locked? true})
                                                    (assoc-in [:data :to-rel] {:rx 0.5 :dy to-dy :a :x :locked? true})
                                                    (assoc-in [:data :label-placeholder?] (= identifier (:identifier editing))))
                                          loop? (assoc-in [:data :edges] [{:y 0} {:x (rect/right (get-in actors [from :data :rect]))} {:y 0}]))]
                                  [identifier (wrap-label (connector/reroute c lookup theme nil)
                                                          #(connector/reroute % lookup theme nil))])))
                         es)]
    {:actors actors :connectors connectors :layout lay :shift shift :dys dys :participants ps :events es
     :content-height (:height origin)
     :rect {:x rx :y ry :width (:width origin) :height height}}))

(defn render-compound
  "`object` with its layout, positions and gfx made from its diagram.
  Original: cCi."
  [object ctx]
  (let [object (with-editing-content object)
        editing (get-in object [:data :editing])
        {:keys [actors connectors layout dys shift rect content-height] ps :participants es :events} (build object ctx)
        at-origin (fn [r] (translate r {:x (- (:x rect)) :y (- (:y rect))}))
        shown-actors (map (fn [{:keys [identifier]}]
                            (let [a (actor/with-activation (get actors identifier) (get dys identifier))]
                              (cond-> a
                                (and (= :participant (:sub-object-type editing)) (= identifier (:identifier editing)))
                                (update-in [:data :gfx] without-text))))
                          ps)
        shown-events (map (fn [{:keys [identifier]}]
                            (cond-> (get connectors identifier)
                              (= identifier (:identifier editing)) (update-in [:data :gfx] without-text)))
                          es)
        positions (merge (into {} (map (fn [{:keys [identifier]}]
                                         (let [a (get actors identifier)]
                                           [identifier {:rect (at-origin (object-rect a))
                                                        :stem-height (get-in a [:data :stem-height])
                                                        :text-rect (at-origin (text-rect a))}]))
                                       ps))
                         (into {} (map (fn [{:keys [identifier]}]
                                         (let [c (get connectors identifier)
                                               {:keys [dy] r :rect} (get-in layout [:events identifier])]
                                           [identifier {:rect (at-origin (translate r shift))
                                                        :dy dy
                                                        :text-rect (at-origin (text-rect c))
                                                        :text-anchor (some-> (get-in c [:data :text-anchor]) (select-keys [:x :y]) at-origin)}]))
                                       es)))]
    (-> object
        (assoc-in [:data :rect] rect)
        (assoc-in [:data :positions] (assoc positions :content-height content-height))
        (assoc-in [:data :gfx] (into [:g] (concat (map #(get-in % [:data :gfx]) shown-actors)
                                                  (map #(get-in % [:data :gfx]) shown-events)))))))

;; ---------------------------------------------------------------------------
;; The parts' places

(defn part-position "Where part `id` is. Original: (get (g0 a) id)." [object id] (get (diagram/positions object) id))

(defn part-rect
  "The rect of part `id` on the board: a participant's box, an event's span.
  Original: the :rect of (g0 a) moved by the object's place (Oq)."
  [object id]
  (some-> (:rect (part-position object id)) (translate (object-rect object))))

(defn part-text-rect
  "Where the text of part `id` is, on the board."
  [object id]
  (some-> (:text-rect (part-position object id)) (translate (object-rect object))))

(defn sub-object-at
  "The part at board point `pos`: an event (the last drawn first) whose span
  holds it, else a participant whose box does. Original: OCh."
  [object pos]
  (or (some (fn [e] (when (some-> (part-rect object (:identifier e)) (rect/contains-point? pos))
                      {:sub-object-type :event :identifier (:identifier e)}))
            (reverse (diagram/events object)))
      (some (fn [p] (when (some-> (part-rect object (:identifier p)) (rect/contains-point? pos))
                      {:sub-object-type :participant :identifier (:identifier p)}))
            (reverse (diagram/participants object)))))

(defmethod render/render-object :sequence-diagram [object ctx] (render-compound object ctx))
