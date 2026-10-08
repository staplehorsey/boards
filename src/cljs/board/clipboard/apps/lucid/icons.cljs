(ns board.clipboard.apps.lucid.icons
  "Which icon of the board's library a Lucidchart icon block is: the icon its class is (a floor plan's bed,
  a UML actor), else one found by the name its class and its text give (the cloud providers' services, a
  generic word like a database or a server) among the icons the library has; the app icon, labelled with
  its name, when it has none. Pure: the library's icons are given as the index of `index`.
  Original: qFf, uFf, nFf, mFf, kFf, iFf, eFf, cFf, $Ef, XEf, VEf, ZEf, aFf, fFf, lFf, rFf, PEf, REf, SEf, MEf and NEf
  (main.js:259771-260046)."
  (:require [board.clipboard.apps.lucid.icon-data :as data]
            [clojure.string :as str]))

(defn- simple
  "`s` in lower case, its letters and digits only. Original: MEf."
  [s]
  (str/replace (str/lower-case s) #"[^a-z0-9]" ""))

(defn- bare
  "`s` without the provider it starts with. Original: NEf."
  [s]
  (str/replace s #"^(?:amazon|aws|azure|microsoft|google|gcp)+" ""))

(defn- by-name
  "{simple name -> the name of the icon} of the icons `ids` of `provider` (the shortest name wins). Original: PEf."
  [provider ids]
  (let [prefixes (get data/prefixes provider)]
    (reduce (fn [m id]
              (let [put (fn [m k] (update m k #(or % id)))]
                (-> m
                    (put (simple id))
                    (put (simple (str/replace id #"-(?:and|for|of|on)-" "-"))))))
            {} (sort-by (juxt count identity) (filter (fn [id] (some #(str/starts-with? id %) prefixes)) ids)))))

(defn index
  "The index of the icons called `names` of the library: {:ids :by-provider}. Original: REf."
  [names]
  (let [ids (set names)]
    {:ids ids :by-provider (into {} (map (fn [p] [p (by-name p ids)])) (keys data/prefixes))}))

(defn- shipped
  "`name` if the library has an icon of it. Original: SEf."
  [idx name]
  (when (contains? (:ids idx) name) name))

(defn- words
  "The words of the name `s` written in camel case or with separators. Original: fFf."
  [s]
  (vec (re-seq #"[A-Z]+(?=[A-Z][a-z])|[A-Z]+(?![a-z])|[A-Z]?[a-z]+|\d+" s)))

(defn- trimmed
  "The text `s` less what is in parentheses, nil when nothing is left. Original: lFf."
  [s]
  (some-> s (str/replace #"\(.*?\)" "") str/trim not-empty))

(defn label
  "The name `s` of a class as words, the first capitalized, nil for none. Original: rFf."
  [s]
  (let [t (str/join " " (words (-> s (str/replace #"[_\-]+" " ") (str/replace #"([a-z])(for|and|of|on)(?=[A-Z])" "$1 $2 "))))]
    (when (seq t) (str (str/upper-case (subs t 0 1)) (subs t 1)))))

;; ---------------------------------------------------------------------------
;; The icons of cloud providers

(defn- named
  "The icon of `provider` called as `key` says (its name or what it is known as). Original: VEf."
  [idx provider key]
  (let [by (get-in idx [:by-provider provider])
        alias (get data/aliases provider)]
    (some (fn [prefix]
            (or (get by (str prefix key))
                (some->> (or (get alias (str prefix key)) (get alias key) (get alias (bare key))) (shipped idx))))
          (get data/prefix-variants provider))))

(defn- plural
  "The icon of `provider` called as `key` says, in the plural or singular. Original: XEf."
  [idx provider key]
  (when (>= (count (bare key)) 3)
    (let [by (get-in idx [:by-provider provider])
          keys (cond-> [key] (str/ends-with? key "y") (conj (str (subs key 0 (dec (count key))) "ies")))]
      (some (fn [prefix]
              (some (fn [k] (some (fn [suffix] (get by (str prefix k suffix))) (cons "" data/plural-endings))) keys))
            (get data/prefix-variants provider)))))

(defn- cuts
  "Where in the letters and digits of `s` its words may end (as an index): between a lower case letter and
  what is not, after a separator, and (`tail?`) in the tail after its last capital. Original: ZEf."
  [s tail?]
  (let [alnum? #(boolean (re-matches #"[A-Za-z0-9]" (str %)))
        cs (vec (keep-indexed (fn [k c] (when (alnum? c) {:c (str c) :after-separator? (and (pos? k) (not (alnum? (nth s (dec k)))))})) s))
        lower? #(boolean (re-matches #"[a-z]" (:c %)))
        trailing (count (take-while lower? (reverse cs)))]
    (set (filter (fn [k]
                   (or (not (and (lower? (nth cs (dec k))) (lower? (nth cs k))))
                       (:after-separator? (nth cs k))
                       (and tail? (< (- (count cs) trailing) k))))
                 (range 1 (count cs))))))

(defn- cut-name
  "The icon of `provider` called as the start of `name` (cut where its words end) says. Original: $Ef."
  [idx provider name tail?]
  (let [m (simple name)
        ends (cuts name tail?)
        by (get-in idx [:by-provider provider])
        alias (get data/aliases provider)]
    (some (fn [prefix]
            (some (fn [t]
                    (when (contains? ends t)
                      (let [t (subs m 0 t)]
                        (or (get by (str prefix t))
                            (some->> (or (get alias t) (get alias (bare t))) (shipped idx))))))
                  (range (dec (count m)) 1 -1)))
          (get data/prefix-variants provider))))

(defn- initials
  "The acronyms in the name `s`, as the names they are known by in lower case. Original: aFf."
  [s]
  (mapcat (fn [[_ t digit]]
            (keep (fn [q]
                    (let [r (str (str/lower-case q)
                                 (when (and (seq digit) (= q t))
                                   (apply str (repeat (dec (js/parseInt digit 10)) (str/lower-case (last q))))))]
                      (when (>= (count r) 2) r)))
                  [t (subs t 0 (dec (count t)))]))
          (re-seq #"([A-Z]{2,6}|[A-Z](?=\d))(\d?)" s)))

(defn- known-by-initials
  "The icon of `provider` known by the acronyms of `s`. Original: cFf."
  [idx provider s]
  (some (fn [d] (some->> (get-in data/abbreviations [provider d]) (shipped idx)))
        (concat (initials s) (initials (str/replace s #"^(?:AWS|Amazon|Azure|Microsoft|Google|GCP)(?=[A-Z])" "")))))

(defn- name-variants
  "The names the service called `s` of `provider` may be known by. Original: eFf."
  [provider s]
  (let [c (cond-> [s] (and (= :gcp provider) (str/starts-with? s "Cloud") (> (count s) 5)) (conj (subs s 5)))
        c (into c (keep #(let [g (str/replace % #"([a-z])(?:for|and|of|on)(?=[A-Z])" "$1")] (when (not= g %) g))) c)]
    (into c (keep #(when (and (> (count %) 4) (str/ends-with? % "s") (not (str/ends-with? % "ss"))) (subs % 0 (dec (count %))))) c)))

(defn- found
  "The icon of `provider` any of the `names` leads to. Original: mFf."
  [idx provider names tail?]
  (or (some #(named idx provider (simple %)) names)
      (some #(plural idx provider (simple %)) names)
      (some #(cut-name idx provider % tail?) names)
      (some #(known-by-initials idx provider %) names)))

(defn- text-ending
  "The part of the class name `c` before the text `d` it ends with, nil when the text isn't what it ends in
  (or what is left is short). Original: the start of nFf."
  [c d]
  (let [k (when d (simple d))]
    (when (and k (>= (count k) 3) (str/ends-with? (simple c) k) (not= (simple c) k))
      (let [t (loop [v (count k) t (count c)]
                (if (and (pos? v) (pos? t))
                  (recur (if (re-matches #"[A-Za-z0-9]" (subs c (dec t) t)) (dec v) v) (dec t))
                  t))
            t (subs c 0 t)]
        (when (>= (count (bare (simple t))) 2) t)))))

(defn- service-icon
  "The icon of the service `c` of `provider` that a block with the text `d` is. Original: nFf."
  [idx provider c d tail?]
  (let [m (text-ending c d)
        q (when m (or (named idx provider (simple m)) (plural idx provider (simple m)) (known-by-initials idx provider m)))]
    (or q
        (found idx provider (name-variants provider c) tail?)
        (some->> (trimmed d) vector (#(found idx provider % false))))))

;; ---------------------------------------------------------------------------
;; Generic icons

(defn- generic-icon
  "The icon of the generic words any of `names` is made of (all, less the first ones, the last that are not
  common). Original: iFf."
  [idx names common?]
  (let [g (fn [s] (some->> (get data/generic (simple s)) (shipped idx)))]
    (some (fn [d]
            (let [ws (words (str/replace d #"[_\-]+" " "))]
              (or (g d)
                  (some #(g (apply str (subvec ws %))) (range 1 (count ws)))
                  (when common? (some g (remove #(contains? data/common-words (str/lower-case %)) (reverse ws)))))))
          names)))

(defn- iot-icon
  "The icon of an AWS IoT service called `s`. Original: kFf."
  [idx s]
  (when-let [[_ thing c] (re-matches #"(?:AWS)?IoT_?(Thing_?|thing)?(.+)" s)]
    (cond
      thing (generic-icon idx [c] false)
      (named idx :aws (simple s)) nil
      :else (some->> (get data/generic (simple c)) (shipped idx)))))

;; ---------------------------------------------------------------------------
;; The icon of a block

(defn classify
  "[provider kind name short-name] of the class of a block that is a cloud or vendor icon, nil for another.
  Original: qFf."
  [class]
  (when (and (string? class) (<= (count class) 128))
    (some (fn [[provider re]]
            (when-let [[_ kind s] (re-matches re class)]
              (let [k (if (contains? data/clean-providers provider)
                        (-> s (str/replace #"(?:Dark|Light)$" "") (str/replace #"([A-Za-z])\d+$" "$1"))
                        s)
                    k (if (= :aws provider) (str/replace k #"\d+(?:Dark|Light)$" "") k)
                    k (if (str/blank? k) s k)
                    m (str/replace s (if (= :aws provider) #"\d+(?:Dark|Light)$" #"(?:Dark|Light)$") "")]
                [provider (not-empty kind) k (if (str/blank? m) s m)])))
          data/patterns)))

(defn icon-class?
  "Whether the class of a block is an icon's. Original: the icon branch of oMf."
  [class]
  (boolean (or (classify class) (contains? data/classes class))))

(defn icon-of
  "{:icon-name :cloud? :label} of the icon that the block of `class` with the text `text` is, nil when its class
  is not an icon's. `idx`: the library's icons, see `index`. Original: uFf."
  [idx class text]
  (if-let [d (get data/classes class)]
    {:icon-name (or (shipped idx d) "app") :cloud? false}
    (let [g (if (and (string? text) (< 200 (count text))) (subs text 0 200) text)]
      (when-let [[provider kind m c] (classify class)]
        (let [aws-2017? (and (= :aws provider) (str/ends-with? class "2017"))
              q (when (= :aws provider) (iot-icon idx m))
              cloud (when (and (not q) (contains? data/prefixes provider) (not (contains? #{"Category" "ArchCategory"} kind)))
                      (service-icon idx provider m g aws-2017?))
              plain (when-not cloud
                      (or q (generic-icon idx (let [names (name-variants provider m)] (if (trimmed g) (conj names (trimmed g)) names))
                                          (not (contains? data/prefixes provider)))))]
          (cond
            cloud {:icon-name cloud :cloud? true}
            plain (cond-> {:icon-name plain :cloud? false} (= "app" plain) (assoc :label (label c)))
            :else {:icon-name "app" :cloud? false :label (label c)}))))))
