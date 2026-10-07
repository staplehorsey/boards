(ns board.sequence-diagram.diagram
  "The data of a sequence diagram object (:sequence-diagram): its participants
  and events, kept at [:data :diagram :participants] and [:data :diagram
  :events] as maps from identifier to {:identifier :content :style :order}
  (events also :from and :to, the identifiers of the participants they join).
  Every function here takes the diagram object and returns it changed.
  Original: board.sequence-diagram.compound.model (m0, n0, g0, u6e, C6e, o0,
  L6e, Y6e, U6e, S6e, Z6e, V6e, T6e, R6e, O6e, P6e, Q6e, a7e, b7e, $6e, E6e;
  main.js:268427-268630), the navigation of board.sequence-diagram.compound
  (UDh, BDh, TDh, EDh, ZCh, ADh; main.js:331395-331740) and e1h/f1h
  (main.js:342948-342964)."
  (:require [clojure.string :as str]
            [uni.core.str-index :as str-index]
            [uni.core.vindex :as vindex]))

(def participant-colors
  "The colors new participants take in turn. Original: f6e."
  [:dark-purple :blue :green :orange :red])

(defn participant-color "Original: g6e." [i] (nth participant-colors (mod i (count participant-colors))))

(def default-event-style "Original: l6e." {:color :light-gray :bg-deco :white})

(defn block-content
  "The content of one paragraph holding `text`. Original: tz with [[:p text]]."
  [text]
  {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content (if (seq text) [text] [])}})

(defn text-of
  "The text of `content` (its paragraphs, a line each)."
  [content]
  (str/join "\n" (map (fn [[_ b]] (apply str (filter string? (:content b))))
                      (sort-by (comp str :idx val) content))))

;; ---------------------------------------------------------------------------
;; Reading. Original: u6e, g0, m0, n0, C6e, o0.

(defn diagram "Original: u6e." [object] (get-in object [:data :diagram]))
(defn positions "Original: g0." [object] (get-in object [:data :positions]))

(defn- ordered [m] (vec (sort-by :order vindex/compare-keys (vals m))))

(defn participants "The participants in order. Original: m0." [object] (ordered (get-in object [:data :diagram :participants])))
(defn events "The events in order. Original: n0." [object] (ordered (get-in object [:data :diagram :events])))
(defn participant "Original: C6e." [object id] (get-in object [:data :diagram :participants id]))
(defn event "Original: o0." [object id] (get-in object [:data :diagram :events id]))

(defn index-of [coll id] (first (keep-indexed (fn [i x] (when (= id (:identifier x)) i)) coll)))

(defn participant-index "Original: ADh." [object id] (index-of (participants object) id))
(defn event-index [object id] (index-of (events object) id))

;; ---------------------------------------------------------------------------
;; Order keys

(defn order-at
  "A key for a new item at `index` among `items` (the one there is pushed
  after it). Original: L6e."
  [items index]
  (vindex/key-between (when (pos? index) (:order (nth items (dec index) nil))) (:order (nth items index nil))))

(defn- others [items id] (vec (remove #(= id (:identifier %)) items)))

;; ---------------------------------------------------------------------------
;; Participants

(defn add-participant
  "A new participant `id` at `index`, named for its place and colored in
  turn. Original: Y6e."
  [object id index]
  (let [ps (participants object)]
    (assoc-in object [:data :diagram :participants id]
              {:identifier id :content (block-content (str "Participant " (inc (count ps))))
               :style {:color (participant-color index)} :order (order-at ps index)})))

(def participant-types
  "The types a participant has, in the order the type picker lists them; a
  plain participant has none. Original: rEh."
  [:participant :actor :database :boundary :control :queue :collections])

(def type-labels
  "Original: qEh."
  {:participant "Participant" :actor "Actor" :database "Database" :boundary "Boundary" :control "Control"
   :queue "Queue" :collections "Collections"})

(def type-icons
  "The icon of each type but the plain participant, by Lucide's names. The
  original's (K8e) are names of its own icon set: single-05, circle-out,
  loop-30, database, layers-2 and list-numbers."
  {:actor "user" :boundary "circle-arrow-out-up-right" :control "repeat" :database "database"
   :collections "layers-2" :queue "list-ordered"})

(defn participant-type
  "The type of participant `id`: :participant when it has none. Original: C6e's :type (gf)."
  [object id]
  (or (:type (participant object id)) :participant))

(defn set-participant-type
  "Participant `id` of `type` (a :participant has none). Original: M6e."
  [object id type]
  (if (= :participant type)
    (update-in object [:data :diagram :participants id] dissoc :type)
    (assoc-in object [:data :diagram :participants id :type] type)))

(defn remove-participant
  "Original: S6e. The events at the participant go with it."
  [object id]
  (-> object
      (update-in [:data :diagram :participants] dissoc id)
      (update-in [:data :diagram :events]
                 (fn [es] (into {} (remove (fn [[_ e]] (or (= id (:from e)) (= id (:to e))))) es)))))

(defn move-participant
  "Participant `id` moved to `index` among the others. Original: $6e."
  [object id index]
  (assoc-in object [:data :diagram :participants id :order] (order-at (others (participants object) id) index)))

(defn duplicate-participant
  "A copy `new-id` of participant `id` right after it. Original: W6e/U6e."
  [object id new-id]
  (let [p (participant object id)
        ps (participants object)]
    (assoc-in object [:data :diagram :participants new-id]
              (cond-> {:identifier new-id :content (:content p) :style (:style p)
                       :order (order-at ps (inc (participant-index object id)))}
                (:type p) (assoc :type (:type p))))))

(defn set-participants-count
  "Participants added or removed from the end until there are `n`.
  Original: f1h."
  [object n id-fn]
  (let [c (count (participants object))]
    (cond (> n c) (reduce (fn [o i] (add-participant o (id-fn) i)) object (range c n))
          (< n c) (reduce (fn [o _] (remove-participant o (:identifier (peek (participants o))))) object (range (- c n)))
          :else object)))

;; ---------------------------------------------------------------------------
;; Events

(defn add-event
  "A new event `id` from participant `from` to `to` at `index`, with
  `content` (empty) and `style` (an arrow head). Original: Z6e and tDh."
  [object id from to index & {:keys [content style]}]
  (assoc-in object [:data :diagram :events id]
            {:identifier id :from from :to to :content (or content (block-content "")) :style (or style {:head :arrow})
             :order (order-at (events object) index)}))

(defn remove-event "Original: T6e." [object id] (update-in object [:data :diagram :events] dissoc id))

(defn move-event
  "Event `id` moved to `index` among the other events. Original: a7e."
  [object id index]
  (assoc-in object [:data :diagram :events id :order] (order-at (others (events object) id) index)))

(defn set-event-endpoints "Original: Q6e." [object id from to]
  (update-in object [:data :diagram :events id] assoc :from from :to to))

(defn set-event-endpoint "Original: P6e (key :from or :to)." [object id k participant-id]
  (assoc-in object [:data :diagram :events id k] participant-id))

(defn set-event-style "Original: O6e." [object id k v] (assoc-in object [:data :diagram :events id :style k] v))

(defn duplicate-event
  "A copy `new-id` of event `id` between `from` and `to`, right after it.
  Original: X6e/V6e."
  [object id new-id from to]
  (let [e (event object id)]
    (assoc-in object [:data :diagram :events new-id]
              {:identifier new-id :from from :to to :content (:content e) :style (:style e)
               :order (order-at (events object) (inc (event-index object id)))})))

(defn toggle-dashed
  "The event drawn dashed, or solid when it was. Original: jDh."
  [object id]
  (set-event-style object id :deco (if (= :dashes (get-in (event object id) [:style :deco])) :outline :dashes)))

(defn flip-event
  "The event the other way round: its ends swapped; a message to the same
  participant has its head and tail swapped instead. Original: R6e."
  [object id]
  (update-in object [:data :diagram :events id]
             (fn [e]
               (if (= (:from e) (:to e))
                 (let [style (or (:style e) {})
                       head (let [h (:head style)] (cond (nil? h) :arrow (= :none h) nil :else h))
                       tail (or (when (not= :none (:tail style)) (:tail style)) :none)]
                   (assoc e :style (cond-> (assoc (dissoc style :head :tail) :head tail)
                                     (some? head) (assoc :tail head))))
                 (assoc e :from (:to e) :to (:from e))))))

;; ---------------------------------------------------------------------------
;; Moving things about. Original: TDh, EDh, ZCh, BDh, UDh.

(defn ends-order
  "[:from :to] when the event goes right (or stays), else [:to :from]: its
  left end first. Original: ZCh."
  [object e]
  (let [ids (mapv :identifier (participants object))
        a (.indexOf ids (:from e)) b (.indexOf ids (:to e))]
    (if (<= a b) [:from :to] [:to :from])))

(defn shifted-endpoint
  "[key participant-id] of event `id`'s `which` (:left or :right) end moved a
  participant `dir` (:left or :right), or nil at the edge. `ends` as `ends-order`
  gives, when known. Original: EDh."
  [object id which dir & [ends]]
  (when-let [e (event object id)]
    (let [[left right] (or ends (ends-order object e))
          k (case which :left left :right right)
          ps (participants object)
          i (when-let [i (participant-index object (get e k))]
              (+ i (case dir :left -1 :right 1)))]
      (when (and i (<= 0 i) (< i (count ps)))
        [k (:identifier (nth ps i))]))))

(defn can-move
  "What event `id` can be moved to: {:can-move-up? :can-move-down?
  :can-slide-left? :can-slide-right? :can-shift-1st-left? … }. Original: TDh."
  [object id]
  (let [ps (mapv :identifier (participants object))
        n (count ps)
        pos (zipmap ps (range))
        es (events object)
        i (index-of es id)
        e (when i (nth es i))
        a (some-> e :from pos) b (some-> e :to pos)
        [first-k second-k] (when (and a b) (if (<= a b) [:from :to] [:to :from]))
        r (when first-k (pos (get e first-k))) s (when second-k (pos (get e second-k)))]
    {:can-move-up? (boolean (and i (> i 0)))
     :can-move-down? (boolean (and i (< i (dec (count es)))))
     :can-slide-left? (boolean (and a b (> a 0) (> b 0)))
     :can-slide-right? (boolean (and a b (< (inc a) n) (< (inc b) n)))
     :can-shift-1st-left? (boolean (and r (> r 0)))
     :can-shift-1st-right? (boolean (and r (< (inc r) n)))
     :can-shift-2nd-left? (boolean (and s (> s 0)))
     :can-shift-2nd-right? (boolean (and s (< (inc s) n)))}))

(defn slide-event
  "Both ends of event `id` moved a participant `dir`, or nil at an edge.
  Original: DDh."
  [object id dir]
  (when-let [e (event object id)]
    (let [ps (participants object)
          d (case dir :left -1 :right 1)
          a (some-> (participant-index object (:from e)) (+ d))
          b (some-> (participant-index object (:to e)) (+ d))]
      (when (and a b (<= 0 a) (< a (count ps)) (<= 0 b) (< b (count ps)))
        (set-event-endpoints object id (:identifier (nth ps a)) (:identifier (nth ps b)))))))

(defn event-target-index
  "Where event `id` goes one step `dir` (:up or :down), or nil. Original: BDh."
  [object id dir]
  (let [es (events object)]
    (when-let [i (index-of es id)]
      (let [j (case dir :up (dec i) :down (inc i))]
        (when (and (<= 0 j) (< j (count es))) j)))))

(defn participant-target-index
  "Where participant `id` goes one step `dir` (:left or :right), or nil.
  Original: IDh."
  [object id dir]
  (let [ps (participants object)]
    (when-let [i (participant-index object id)]
      (let [j (case dir :left (dec i) :right (inc i))]
        (when (and (<= 0 j) (< j (count ps))) j)))))

(defn next-sub-object
  "The sub-object one step `dir` from `sub` ({:sub-object-type :identifier}),
  or nil: along the participants, down from a participant to the first
  event, along the events up and down (up from the first goes to the first
  participant). Original: UDh."
  [object {:keys [sub-object-type identifier]} dir]
  (let [ps (participants object)
        es (events object)]
    (case sub-object-type
      :participant (let [i (index-of ps identifier)]
                     (when i
                       (case dir
                         :left (when (> i 0) {:sub-object-type :participant :identifier (:identifier (nth ps (dec i)))})
                         :right (when (< i (dec (count ps))) {:sub-object-type :participant :identifier (:identifier (nth ps (inc i)))})
                         :down (when-let [e (first es)] {:sub-object-type :event :identifier (:identifier e)})
                         nil)))
      :event (let [i (index-of es identifier)]
               (when i
                 (case dir
                   :up (if (zero? i)
                         (when-let [p (first ps)] {:sub-object-type :participant :identifier (:identifier p)})
                         {:sub-object-type :event :identifier (:identifier (nth es (dec i)))})
                   :down (when (< i (dec (count es))) {:sub-object-type :event :identifier (:identifier (nth es (inc i)))})
                   nil)))
      nil)))

(defn first-sub-object
  "The sub-object a diagram starts with: its first participant. Original: the
  :sequence-diagram first-sub-object (Mdn)."
  [object]
  (when-let [p (first (participants object))] {:sub-object-type :participant :identifier (:identifier p)}))

;; ---------------------------------------------------------------------------
;; New diagrams. Original: e1h, E6e.

(defn new-diagram
  "The diagram of a new sequence diagram object: one participant, `id`.
  Original: e1h."
  [id]
  (diagram (add-participant {:data {:diagram {:participants {} :events {}}}} id 0)))

(defn plain-text
  "The diagram as text: its participants, then its events. Original:
  :sequence-diagram plain-text (pGg)."
  [object]
  (let [ps (participants object)
        names (into {} (map (fn [p] [(:identifier p) (text-of (:content p))])) ps)]
    (str/join "\n"
              (concat (map #(names (:identifier %)) ps)
                      (map (fn [e] (str (names (:from e)) " -> " (names (:to e))
                                        (when-let [t (not-empty (text-of (:content e)))] (str ": " t))))
                           (events object))))))
