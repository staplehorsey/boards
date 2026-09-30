(ns geom.paper
  "Vector paths stored on shape objects (`:path`).

  The original client serializes them in paper.js's JSON export format:
    [\"Path\", {\"applyMatrix\": true, \"segments\": [[point, handle-in, handle-out] ...], \"closed\": true}]
  and [\"CompoundPath\", {\"applyMatrix\": true, \"children\": [path ...]}].
  Segments keep their exact numbers so documents round-trip unchanged.")

(declare ->json)

(deftype Path [kind segments closed? children]
  IEquiv
  (-equiv [_ other]
    (and (instance? Path other)
         (let [^Path other other]
           (and (= kind (.-kind other)) (= segments (.-segments other))
                (= closed? (.-closed? other)) (= children (.-children other))))))
  IHash
  (-hash [_] (hash [kind segments closed? children]))
  IPrintWithWriter
  (-pr-writer [this writer _] (-write writer (str "#paper " (pr-str (->json this))))))

(defn- ->data [^Path p]
  (if (= "CompoundPath" (.-kind p))
    ["CompoundPath" (cond-> {"applyMatrix" true}
                      (seq (.-children p)) (assoc "children" (mapv ->data (.-children p))))]
    ["Path" (cond-> {"applyMatrix" true}
              (seq (.-segments p)) (assoc "segments" (.-segments p))
              (.-closed? p) (assoc "closed" true))]))

(defn- <-data [[kind props]]
  (if (= "CompoundPath" kind)
    (Path. kind nil false (mapv <-data (get props "children")))
    (Path. kind (vec (get props "segments")) (boolean (get props "closed")) nil)))

(defn ->json [p] (js/JSON.stringify (clj->js (->data p))))

(defn from-json [s]
  (when-not (string? s) (throw (js/Error. "#paper value must be string.")))
  (<-data (js->clj (js/JSON.parse s))))

(defn path [segments closed?] (Path. "Path" (vec segments) closed? nil))

(defn- translate-segment [seg dx dy]
  (if (number? (first seg))
    [(+ (first seg) dx) (+ (second seg) dy)]
    (assoc seg 0 (let [[x y] (first seg)] [(+ x dx) (+ y dy)]))))

(defn translate
  "Moves path `p` by (dx, dy). Handles are relative to their points."
  [^Path p dx dy]
  (if (= "CompoundPath" (.-kind p))
    (Path. (.-kind p) nil false (mapv #(translate % dx dy) (.-children p)))
    (Path. (.-kind p) (mapv #(translate-segment % dx dy) (.-segments p)) (.-closed? p) nil)))

(defn path? [x] (instance? Path x))
