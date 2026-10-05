(ns board.object.model.move
  "Translating an object: its rects, stored path and rendered gfx. The
  original re-renders the object after moving it (board.object.state.move,
  FN); translating the stored render gives the same result for a plain move."
  (:require [clojure.string :as str]
            [geom.paper :as paper]
            [geom.rect :as rect]))

(defn- fmt
  "Formats a number like paper.js path data: up to 5 decimals, no trailing zeros."
  [n]
  (let [r (/ (js/Math.round (* n 100000)) 100000)]
    (str r)))

(def ^:private coord-roles
  "For each absolute path command, the role of each argument: :x, :y or nil."
  {"M" [:x :y] "L" [:x :y] "T" [:x :y] "H" [:x] "V" [:y]
   "C" [:x :y :x :y :x :y] "S" [:x :y :x :y] "Q" [:x :y :x :y]
   "A" [nil nil nil nil nil :x :y]})

(defn translate-path-data
  "Moves the absolute coordinates of SVG path data `d`; relative commands and
  the text of untouched numbers stay as they are."
  [d dx dy]
  (loop [parts (re-seq #"[A-Za-z]|-?(?:\d+\.?\d*|\.\d+)(?:e[-+]?\d+)?|[^A-Za-z\d.\-]+" d)
         cmd nil i 0 out []]
    (if-let [p (first parts)]
      (cond
        (re-matches #"[A-Za-z]" p) (recur (rest parts) p 0 (conj out p))
        (re-matches #"[^A-Za-z\d.\-]+" p) (recur (rest parts) cmd i (conj out p))
        :else
        (let [roles (get coord-roles cmd)
              role (when roles (nth roles (mod i (count roles))))
              n (js/parseFloat p)
              text (case role :x (fmt (+ n dx)) :y (fmt (+ n dy)) p)]
          (recur (rest parts) cmd (inc i) (conj out text))))
      (str/join out))))

(def ^:private x-attrs #{:x :x1 :x2 :cx})
(def ^:private y-attrs #{:y :y1 :y2 :cy})

(defn- translate-points [s dx dy]
  (->> (str/split (str/trim s) #"[\s,]+")
       (map js/parseFloat)
       (partition 2)
       (map (fn [[x y]] (str (fmt (+ x dx)) "," (fmt (+ y dy)))))
       (str/join " ")))

(defn- translate-transform
  "Moves the rotation centers of `rotate(a cx cy)` transforms."
  [s dx dy]
  (str/replace s #"rotate\(\s*(-?[\d.]+)[\s,]+(-?[\d.]+)[\s,]+(-?[\d.]+)\s*\)"
               (fn [[_ a cx cy]]
                 (str "rotate(" a " " (fmt (+ (js/parseFloat cx) dx)) " " (fmt (+ (js/parseFloat cy) dy)) ")"))))

(defn- translate-attrs [attrs dx dy]
  (reduce-kv (fn [m k v]
               (assoc m k (cond
                            (and (x-attrs k) (number? v)) (+ v dx)
                            (and (y-attrs k) (number? v)) (+ v dy)
                            (and (= :d k) (string? v)) (translate-path-data v dx dy)
                            (and (= :points k) (string? v)) (translate-points v dx dy)
                            (and (= :transform k) (string? v)) (translate-transform v dx dy)
                            :else v)))
             attrs attrs))

(defn translate-gfx
  "Moves hiccup render `g` by (dx, dy)."
  [g dx dy]
  (cond
    (and (vector? g) (keyword? (first g)))
    (into [(first g)]
          (map (fn [child]
                 (if (map? child) (translate-attrs child dx dy) (translate-gfx child dx dy))))
          (rest g))

    (sequential? g) (mapv #(translate-gfx % dx dy) g)
    :else g))

(defn- translate-rect [r delta] (when r (rect/translate r delta)))

(defmulti snapping-rect
  "The rect `object` snaps by when moved. Original: snapping-rect (yN)."
  (fn [object] (get-in object [:data :object-type])))

(defmethod snapping-rect :default [object] (get-in object [:data :rect]))

(defmulti translate-object
  "`object` moved by `delta` {:x :y}."
  (fn [object _delta] (get-in object [:data :object-type])))

(defmethod translate-object :default [object {dx :x dy :y :as delta}]
  (if (and (zero? dx) (zero? dy))
    object
    (update object :data
            (fn [data]
              (cond-> data
                (:rect data) (update :rect translate-rect delta)
                (:text-rect data) (update :text-rect translate-rect delta)
                (:text-content-rect data) (update :text-content-rect translate-rect delta)
                (map? (:content data))
                (update :content (fn [content]
                                   (update-vals content (fn [block]
                                                          (cond-> block
                                                            (:rect block) (update :rect translate-rect delta)
                                                            (:text-rect block) (update :text-rect translate-rect delta))))))
                (paper/path? (:path data)) (update :path paper/translate dx dy)
                ;; :rgfx is relative to the rect and needs no change.
                (:gfx data) (update :gfx translate-gfx dx dy))))))
