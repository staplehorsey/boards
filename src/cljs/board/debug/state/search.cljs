(ns board.debug.state.search
  "Chunk highlighting: the board's text split into the chunks the AI search
  reads it in, each chunk the text of objects lying together, no more than
  the slider's characters (5000 by default) where it can be helped, and the
  chunks' rects outlined on the board while the highlighting is on. Original:
  board.debug.state.search (yah: the chunks; xah, B4h: the slider; vah, A4h:
  the highlighting; rah, qah, jah, iah, pah, lah, kah, fah, oah, nah, mah:
  main.js:317947-318035, 493336-493372)."
  (:require [board.object.render :as render]
            [clojure.set :as set]
            [clojure.string :as str]
            [geom.rect :as rect]
            [items.state]
            [uni.flow :as flow]))

(def default-slider-value "Original: xah." 5000)

(flow/reg-sub ::root ::root)
(flow/reg-sub ::chunk-highlighting-active? (fn [root] (boolean (:chunk-highlighting-active? root))) [::root])
(flow/reg-sub ::slider-value (fn [root] (or (:slider-value root) default-slider-value)) [::root])

(defn set-chunk-highlighting-active
  "Original: Bah."
  [db active?] (assoc-in db [::root :chunk-highlighting-active?] (boolean active?)))

(defn set-slider-value
  "Original: Cah."
  [db v] (assoc-in db [::root :slider-value] v))

(flow/reg-event ::set-chunk-highlighting-active set-chunk-highlighting-active)
(flow/reg-event ::set-slider-value set-slider-value)

(defn- parent-id [o] (get-in o [:data :parent-object-id]))
(defn- rect-of [o] (let [r (get-in o [:data :rect])] (when (every? number? (map r [:x :y :width :height])) r)))

(defn object-text
  "The text of `o`, on one line. Original: wD with rah's line joins."
  [o]
  (some-> (render/text-of o) (str/replace "\n" " ") (str/replace "  " " ") not-empty))

(defn- make-chunk
  "A chunk of `objects` (a map by id): its objects and the rect around them. Original: jah (gah)."
  [objects]
  (let [rs (keep rect-of (vals objects))]
    {:objects objects :rect (when (seq rs) (rect/bounding-rect rs))}))

(defn- text-length [{:keys [objects]}] (reduce + 0 (map #(count (or (:text %) "")) (vals objects))))

(defn- roots
  "The objects of `objects` whose parent isn't among them. Original: Exb."
  [objects]
  (remove #(contains? objects (parent-id %)) (vals objects)))

(defn- with-descendants
  "The ids of `ids` and of the objects of `objects` in them. Original: fah."
  [ids objects]
  (let [in? (fn in? [o seen]
              (let [p (parent-id o)]
                (cond (nil? p) false
                      (contains? ids p) true
                      (seen p) false
                      :else (recur (get objects p) (conj seen p)))))]
    (into ids (comp (filter #(in? % #{(:item-id %)})) (map :item-id)) (vals objects))))

(defn- half
  "The ids of the roots in the first half of the chunk: those left of its
  middle when it is wide, else above it (those with no rect by their place in
  the order). Original: kah."
  [roots rect wide?]
  (let [mid (fn [r] (if wide? (+ (:x r) (/ (:width r) 2)) (+ (:y r) (/ (:height r) 2))))]
    (set (keep-indexed (fn [i o]
                         (when (if-let [r (rect-of o)]
                                 (<= (mid r) (mid rect))
                                 (<= i (/ (count roots) 2)))
                           (:item-id o)))
                       roots))))

(defn- first-half
  "Original: lah."
  [roots rect]
  (let [wide? (and rect (>= (:width rect) (:height rect)))
        d (half roots rect wide?)]
    (if (< (count d) (count roots)) d (half roots rect (not wide?)))))

(defn split
  "`chunk` as chunks of at most `limit` characters where its objects can be
  divided: apart by their roots (the first half and the rest), else the
  one root and what is in it. Original: pah."
  [{:keys [objects rect] :as c} limit]
  (let [rs (roots objects)]
    (cond
      (> (count rs) 1)
      (let [g (with-descendants (first-half rs rect) objects)
            rest-ids (set/difference (set (keys objects)) g)]
        (if (and (seq g) (seq rest-ids))
          (vec (mapcat (fn [ids]
                         (let [y (make-chunk (select-keys objects ids))]
                           (if (> (text-length y) limit) (split y limit) [y])))
                       [g rest-ids]))
          [c]))

      (> (count objects) 1)
      (let [root (first rs)
            others (dissoc objects (:item-id root))
            parts (split (make-chunk others) limit)]
        (update parts 0 (fn [p] (make-chunk (assoc (:objects p) (:item-id root) root)))))

      :else [c])))

(defn- position-key [o] (let [r (rect-of o)] (if r [(:y r) (:x r)] [0 0])))

(defn chunk-text
  "The text of a chunk: its roots in the order they lie, each with what is in
  it, paragraphs apart. Original: oah (nah, mah)."
  [{:keys [objects]}]
  (->> (sort-by position-key (roots objects))
       (map (fn [root]
              (let [ids (disj (with-descendants #{(:item-id root)} objects) (:item-id root))
                    texts (map :text (cons root (sort-by position-key (map objects ids))))]
                (not-empty (str/join "\n\n" (remove str/blank? texts))))))
       (remove nil?)
       (str/join "\n\n")
       not-empty))

(defn chunks
  "The chunks of the `objects` (a seq of objects) of a board for a `limit`:
  [{:objects :rect :text}], the ones with text. Original: rah and qah."
  [objects limit]
  (let [by-id (into {} (map (fn [o] [(:item-id o) (assoc o :text (object-text o))])) objects)
        whole (make-chunk by-id)
        parts (if (> (text-length whole) limit) (split whole limit) [whole])]
    (->> parts
         (map #(assoc % :text (chunk-text %)))
         (filter :text)
         vec)))

(flow/reg-sub ::chunks
              ;; Original: yah, over the board's live objects.
              (fn [{:keys [children limit]} _file-id]
                (chunks (remove :deleted (filter #(= :object (:item-type %)) (vals children))) limit))
              (fn [file-id] {:children [:items.state/parent-children file-id] :limit [::slider-value]}))

(flow/reg-sub ::highlighted-chunk-rects
              ;; Original: zah.
              (fn [cs _file-id] (vec (keep :rect cs)))
              (fn [file-id] [::chunks file-id]))
