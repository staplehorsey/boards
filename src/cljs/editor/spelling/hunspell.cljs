(ns editor.spelling.hunspell
  "Checking words against a hunspell dictionary (an .aff file of affix rules
  and .dic files of words with affix flags). Original: the hunspell module
  (hunspell-asm, main.js app.spellcheck: create, addDictionary, spell,
  addWord), which this reads in cljs: words with their prefixes and suffixes
  (and both, for the rules that cross), ICONV, BREAK, and the case rules of
  hunspell's spell (a lower case entry takes its capitalized and upper case
  forms, a capitalized one only its own).
  TODO(port): compounding (COMPOUNDFLAG, COMPOUNDRULE …): a pack that has it
  isn't checked (`supported?`), and affixes on affixes (continuation
  classes); suggestions (suggest)."
  (:require [clojure.string :as str]))

(defn- parse-flags
  "The flags of `s`: one per character (the default), per two characters
  (FLAG long), or per number (FLAG num)."
  [s flag-type]
  (cond (empty? s) []
        (= :long flag-type) (mapv #(apply str %) (partition-all 2 (array-seq (js/Array.from s))))
        (= :num flag-type) (str/split s #",")
        :else (mapv str (array-seq (js/Array.from s)))))

(defn- condition-regex
  "The condition of an affix rule as a regex anchored at the end of a
  suffix's stem or the start of a prefix's; nil when it takes any stem."
  [condition suffix?]
  (when-not (= "." condition)
    (let [source (if suffix? (str "(?:" condition ")$") (str "^(?:" condition ")"))]
      (try (js/RegExp. source "u")
           (catch :default _ (try (js/RegExp. source) (catch :default _ nil)))))))

(defn- affix-rule [flag cross? kind fields flag-type]
  (let [[strip add condition] fields
        [add cont] (str/split (if (= "0" add) "" add) #"/" 2)]
    {:flag flag :cross? cross? :kind kind
     :strip (if (= "0" strip) "" strip)
     :add (or add "")
     :cont (parse-flags cont flag-type)
     :cond (condition-regex (or condition ".") (= :sfx kind))}))

(def ^:private ordinal-rules #{"n*1t" "n*mp"})

(defn parse-aff
  "The settings of affix file `text`: {:prefixes :suffixes (rules) :iconv
  (pairs) :break (patterns) :keepcase :forbidden :needaffix :only-in-compound
  (flags) :compounds? (it has compound rules this doesn't read)}."
  [text]
  (let [lines (str/split text #"\r?\n")
        flag-type (or (some (fn [l]
                              (let [[k v] (str/split (str/trim l) #"\s+")]
                                (when (= "FLAG" k) (case v "long" :long "num" :num :single))))
                            lines)
                      :single)
        crosses (volatile! {})]
    (reduce
     (fn [aff line]
       (let [parts (str/split (str/trim line) #"\s+")
             [k a b c] parts
             numeric? #(boolean (re-matches #"\d+" (or % "")))]
         (case k
           ("PFX" "SFX")
           (let [kind (if (= "PFX" k) :pfx :sfx)]
             (if (and (#{"Y" "N"} b) (numeric? c) (= 4 (count parts)))
               (do (vswap! crosses assoc [kind a] (= "Y" b)) aff)
               (update aff (if (= :pfx kind) :prefixes :suffixes) conj
                       (affix-rule a (get @crosses [kind a]) kind (subvec (vec parts) 2) flag-type))))
           "ICONV" (if (numeric? a) aff (update aff :iconv conj [a b]))
           "BREAK" (if (numeric? a) aff (update aff :break conj a))
           "KEEPCASE" (assoc aff :keepcase (first (parse-flags a flag-type)))
           "FORBIDDENWORD" (assoc aff :forbidden (first (parse-flags a flag-type)))
           ("NEEDAFFIX" "PSEUDOROOT") (assoc aff :needaffix (first (parse-flags a flag-type)))
           "ONLYINCOMPOUND" (assoc aff :only-in-compound (first (parse-flags a flag-type)))
           ("COMPOUNDFLAG" "COMPOUNDBEGIN" "COMPOUNDMIDDLE" "COMPOUNDEND") (assoc aff :compounds? true)
           "COMPOUNDRULE" (if (or (numeric? a) (ordinal-rules a)) aff (assoc aff :compounds? true))
           aff)))
     {:prefixes [] :suffixes [] :iconv [] :break [] :flag-type flag-type}
     lines)))

(defn supported?
  "Whether `aff` (from parse-aff) is something this checks words with."
  [aff]
  (not (:compounds? aff)))

(defn- add-words!
  "Adds the words of dictionary file `text` to `words` (a js/Map of word ->
  array of flags)."
  [^js words text flag-type]
  (let [lines (.split text #"\r?\n")]
    (dotimes [i (.-length lines)]
      (let [line (aget lines i)]
        (when-not (or (empty? line) (= "#" (subs line 0 1)) (and (zero? i) (re-matches #"\d+" line)))
          (let [line (str/replace line "\\/" "\u0001")
                word-end (let [w (re-find #"^[^\s]*" line)] w)
                slash (.indexOf word-end "/")
                word (str/replace (if (neg? slash) word-end (subs word-end 0 slash)) "\u0001" "/")
                flags (if (neg? slash) [] (parse-flags (subs word-end (inc slash)) flag-type))
                known (.get words word)]
            (.set words word (if known (.concat known (clj->js flags)) (clj->js flags)))))))))

(defn make
  "A dictionary from affix file text `aff-text` and word lists `dic-texts`."
  [aff-text dic-texts]
  (let [aff (parse-aff aff-text)
        words (js/Map.)]
    (doseq [t dic-texts] (add-words! words t (:flag-type aff)))
    (assoc aff :words words)))

(defn add-word!
  "Makes `word` valid. Original: addWord."
  [{:keys [^js words]} word]
  (when-not (.has words word) (.set words word #js []))
  nil)

(defn- has-flag? [^js flags flag] (and flag (.includes flags flag)))

(defn- usable-root?
  "Whether the entry with `flags` is a word on its own (`affixed?`: or the
  stem of an affixed one)."
  [{:keys [forbidden needaffix only-in-compound]} flags affixed?]
  (and (not (has-flag? flags forbidden))
       (not (has-flag? flags only-in-compound))
       (or affixed? (not (has-flag? flags needaffix)))))

(defn- stem-entry [{:keys [^js words] :as dict} stem flags-needed]
  (when-let [flags (.get words stem)]
    (when (and (usable-root? dict flags true) (every? #(has-flag? flags %) flags-needed))
      flags)))

(defn- suffix-stems
  "[rule stem] for the suffix rules that could have made `w`."
  [{:keys [suffixes]} w cross-only?]
  (for [{:keys [add strip cross?] :as r} suffixes
        :when (and (or (not cross-only?) cross?) (.endsWith w add) (> (count w) (count add)))
        :let [stem (str (subs w 0 (- (count w) (count add))) strip)]
        :when (and (seq stem) (or (nil? (:cond r)) (.test ^js (:cond r) stem)))]
    [r stem]))

(defn- prefix-stems [{:keys [prefixes]} w]
  (for [{:keys [add strip] :as r} prefixes
        :when (and (.startsWith w add) (> (count w) (count add)))
        :let [stem (str strip (subs w (count add)))]
        :when (and (seq stem) (or (nil? (:cond r)) (.test ^js (:cond r) stem)))]
    [r stem]))

(defn- affixed-word?
  "Whether `w` is a word with a suffix, a prefix, or both."
  [dict w]
  (boolean
   (or (some (fn [[r stem]] (stem-entry dict stem [(:flag r)])) (suffix-stems dict w false))
       (some (fn [[p stem]]
               (or (stem-entry dict stem [(:flag p)])
                   (and (:cross? p)
                        (some (fn [[s stem2]] (stem-entry dict stem2 [(:flag p) (:flag s)]))
                              (suffix-stems dict stem true)))))
             (prefix-stems dict w)))))

(defn- known-form?
  "Whether `w`, as spelled, is a word. `lowered?`: it is the lower case
  form of the word being checked, which a KEEPCASE entry doesn't take."
  [{:keys [^js words keepcase] :as dict} w lowered?]
  (let [flags (.get words w)]
    (or (and flags
             (not (and lowered? (has-flag? flags keepcase)))
             (usable-root? dict flags false))
        (affixed-word? dict w))))

(defn- captype [w]
  (let [letters (filter #(not= (.toLowerCase %) (.toUpperCase %)) (array-seq (js/Array.from w)))
        caps (count (filter #(= % (.toUpperCase %)) letters))
        first-cap? (and (seq w) (let [c (first (js/Array.from w))] (and (not= (.toLowerCase c) (.toUpperCase c)) (= c (.toUpperCase c)))))]
    (cond (zero? caps) :nocap
          (and (= 1 caps) first-cap?) :initcap
          (= caps (count letters)) :allcap
          first-cap? :huhinitcap
          :else :huhcap)))

(defn- init-cap [w]
  (let [[c & more] (array-seq (js/Array.from w))] (str (.toUpperCase c) (apply str more))))

(defn- case-ok?
  "hunspell's case rules for word `w`."
  [dict w]
  (case (captype w)
    (:nocap :huhcap :huhinitcap) (known-form? dict w false)
    :initcap (or (known-form? dict w false) (known-form? dict (.toLowerCase w) true))
    :allcap (or (known-form? dict w false)
                (known-form? dict (init-cap (.toLowerCase w)) true)
                (known-form? dict (.toLowerCase w) true))))

(def ^:private default-break ["-" "^-" "-$"])

(defn- spell* [{:keys [break] :as dict} w depth]
  (or (case-ok? dict w)
      (and (< depth 3)
           (boolean
            (some (fn [p]
                    (cond
                      (str/starts-with? p "^") (let [p (subs p 1)]
                                                 (and (.startsWith w p) (> (count w) (count p))
                                                      (spell* dict (subs w (count p)) (inc depth))))
                      (str/ends-with? p "$") (let [p (subs p 0 (dec (count p)))]
                                               (and (.endsWith w p) (> (count w) (count p))
                                                    (spell* dict (subs w 0 (- (count w) (count p))) (inc depth))))
                      :else (some (fn [i]
                                    (and (spell* dict (subs w 0 i) (inc depth))
                                         (spell* dict (subs w (+ i (count p))) (inc depth))))
                                  (filter #(= p (subs w % (+ % (count p))))
                                          (range 1 (- (count w) (count p)))))))
                  (if (seq break) break default-break))))))

(defn spell?
  "Whether `word` is spelled right. Original: spell."
  [{:keys [iconv] :as dict} word]
  (boolean (spell* dict (reduce (fn [w [from to]] (str/replace w from to)) word iconv) 0)))
