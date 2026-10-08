(ns board.clipboard.apps.lucid.text
  "The text of a Lucidchart object: its text areas ({\"t\": text, \"m\": marks}, a mark being
  {\"s\" start \"e\" end \"n\" name \"v\" value}) put together, and read as blocks: a block a line,
  a list item when the line's block marks say so, its pieces bold, italic, struck, underlined or
  linked as the marks say; and the size and alignment most of it has.
  Original: board.clipboard.lucid.text (AIf, IIf, CIf, DIf, FIf, EIf, wIf, xIf; main.js:261193-261355)."
  (:require [board.clipboard.apps.build :as build]
            [board.clipboard.apps.lucid.read :as read]
            [clojure.string :as str]))

(def ^:private excluded-areas
  #{"poolPrimaryTitleKey" "FrameTitle" "Placeholder" "FloatingTitle" "AttributionText"})

(def ^:private title-order ["Title" "t_header" "Header" "DialogTitle" "State" "Text"])

(defn- area-order
  "How the text area `k` sorts among the others: a named field first (in the order of the
  names), then by what its name starts with and its number. Original: AIf."
  [fields k]
  (if-let [i (get fields k)]
    [0 i]
    (let [[_ prefix digits] (re-find #"^(.*\D)?(\d*)$" k)
          at (.indexOf (to-array title-order) k)]
      [1 [(if (neg? at) (count title-order) at) (or prefix "") (if (seq digits) (js/parseInt digits 10) -1) k]])))

(defn text-area
  "{:t text :m [marks]} of all the text areas of `props` (those named by its FieldNames first, in
  order), nil when it has none. Original: AIf."
  [props]
  (let [fields (into {} (keep-indexed (fn [i n] (when (string? n) [(str "t_" n) i]))) (when (sequential? (:FieldNames props)) (:FieldNames props)))
        entries (->> props
                     (keep (fn [[k v]]
                             (let [k (name k)]
                               (when (and (map? v) (string? (:t v)) (or (nil? (:m v)) (sequential? (:m v)))
                                          (not (excluded-areas k)) (not (str/blank? (:t v))))
                                 [(area-order fields k) k v]))))
                     (sort-by first)
                     (reduce (fn [[seen out] [o k v]] (if (seen (:t v)) [seen out] [(conj seen (:t v)) (conj out [o k v])])) [#{} []])
                     second)
        title? (and (> (count entries) 1) (contains? fields (second (first entries))))]
    (when (seq entries)
      (reduce (fn [{:keys [t m]} [i [_ _ v]]]
                (let [shift (if (empty? t) 0 (inc (count t)))
                      marks (cond-> (mapv (fn [x] (cond-> x
                                                    (number? (:s x)) (update :s + shift)
                                                    (number? (:e x)) (update :e + shift)))
                                          (filter map? (:m v)))
                              (and title? (zero? i)) (conj {:s 0 :e (count (:t v)) :n "b" :v true}))]
                  {:t (if (empty? t) (:t v) (str t "\n" (:t v))) :m (into m marks)}))
              {:t "" :m []} (map-indexed vector entries)))))

(def ^:dynamic *emoji*
  "How to find the character of the emoji called a name (a function of it, nil for none), or nil without a
  list of emoji. Original: the second argument of wIf."
  nil)

(defn- unemoji [s]
  (str/replace s #"\{\{:([A-Za-z0-9_+\-]+):\}\}" (fn [[_ n]] (or (when *emoji* (*emoji* n)) (str ":" n ":")))))

(defn plain
  "The text of `area` ({:t ..}) as a title: its emoji as :names:, its spaces single, trimmed;
  nil when it has none. Original: xIf."
  [area]
  (when (string? (:t area))
    (when (> (count (:t area)) 100000) (read/reject! :too-large))
    (not-empty (str/trim (str/replace (unemoji (:t area)) #"\s+" " ")))))

(def ^:private block-marks #{"p" "mb" "ir" "il" "a" "t" ":t" "l"})

(defn- marks-at
  "{name value} of the marks of `marks` that cover character `i`. Original: FIf."
  [marks i]
  (reduce (fn [m {:keys [n v s e]}] (if (and (<= s i) (< i e)) (assoc m n v) m)) {} marks))

(defn- piece-leaf
  "The leaf of text `s` in the style `st` (name -> value). Original: CIf."
  [s st]
  (let [link (when (sequential? (get st "lk"))
               (some #(when (and (map? %) (= "ext" (:tp %))) (:url %)) (get st "lk")))]
    {:text (unemoji s)
     :marks (cond-> []
              (and (string? link) (build/http-url? link)) (conj [:a {:href link}])
              (get st "u") (conj :u)
              (get st "k") (conj :s)
              (get st "i") (conj :i)
              (get st "b") (conj :b))}))

(defn- cut-points
  "The ends of the stretches of [start end) on which the style or a line break changes."
  [start end boundaries breaks]
  (->> (concat [start end] (filter #(< start % (inc end)) boundaries)
               (mapcat (fn [p] [p (inc p)]) (filter #(<= start % end) breaks)))
       (filter #(<= start % end))
       distinct sort))

(defn read-area
  "{:blocks [{:tag :indent :leaves}] :font-size :align} of text `area` ({:t :m}): a block a line,
  nil for no text. `soft-returns?`: whether the object's text has soft returns (else they
  break lines). Original: IIf."
  [{:keys [t m]} soft-returns?]
  (when (and (string? t) (not (str/blank? t)))
    (when (> (count t) 100000) (read/reject! :too-large))
    (let [k (count t)
          valid (filterv (fn [x] (and (map? x) (string? (:n x)) (number? (:s x)) (<= 0 (:s x) k)
                                      (or (nil? (:e x)) (and (number? (:e x)) (<= (:s x) (:e x) k)))))
                         m)
          indexed (map-indexed vector valid)
          block-level (->> indexed (filter (fn [[_ x]] (block-marks (:n x)))) (sort-by (fn [[i x]] [(:s x) i])))
          chars (->> indexed (remove (fn [[_ x]] (block-marks (:n x)))) (take 500)
                     (map (fn [[i x]] [i (update x :e #(or % k))]))
                     (sort-by (fn [[i x]] [(:s x) i])))
          breaks (filterv #(or (= 10 (.charCodeAt t %)) (and (= 8232 (.charCodeAt t %)) (not soft-returns?)))
                          (range k))
          lows (filterv #(let [c (.charCodeAt t %)] (or (= 8232 c) (= 10 c))) (range k))
          starts (cons 0 (map inc breaks))
          ends (concat breaks [k])
          boundaries (vec (sort (distinct (mapcat (fn [[_ x]] [(:s x) (:e x)]) chars))))
          sizes (atom {})
          lines (loop [ranges (map vector starts ends) active [] pending chars out []]
                  (if-let [[a b] (first ranges)]
                    (let [[active pending] (loop [active active pending pending]
                                             (if (and (seq pending) (< (:s (second (first pending))) b))
                                               (recur (conj active (first pending)) (rest pending))
                                               [active pending]))
                          active (filterv (fn [[_ x]] (< a (:e x))) active)
                          covering (map second (sort-by first active))
                          pieces (partition 2 1 (cut-points a b boundaries lows))
                          leaves (vec (keep (fn [[from to]]
                                              (let [st (marks-at covering from)
                                                    s (subs t from to)
                                                    size (let [x (get st "s")] (if (number? x) x 22.22222222222222))]
                                                (swap! sizes update size (fnil + 0) (- to from))
                                                (cond (= 8232 (.charCodeAt s 0)) {:text "" :marks [:soft-return]}
                                                      (seq s) (piece-leaf s st))))
                                            (filter (fn [[from to]] (< from to)) pieces)))
                          style (reduce (fn [acc [_ x]] (if (<= a (:s x) b) (assoc acc (:n x) (:v x)) acc)) {} block-level)]
                      (recur (rest ranges) active pending
                             (conj out {:style style
                                        :block {:tag (case (get style "t") "ul" :ul "ol" :ol :p) :indent 0 :leaves leaves}})))
                    out))
          dominant (->> @sizes (sort-by (fn [[size n]] [(- n) size])) ffirst)]
      {:blocks (mapv :block lines)
       :font-size (or dominant 22.22222222222222)
       :align (case (get-in (first lines) [:style "a"]) "center" :center "right" :right "left" :left nil)})))
