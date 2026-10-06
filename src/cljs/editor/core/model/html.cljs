(ns editor.core.model.html
  "Reading pasted HTML into blocks: paragraphs, headings, code blocks, lists
  (with their nesting and checkboxes, and Word's lists) and text with bold,
  italic, strikethrough, code and links. What the target supports decides what
  is kept: a block its editor has no tag for becomes the nearest it has, and
  a mark it doesn't support goes while its text stays. :shortcodes: of
  emojis become the emojis. Original: editor.core.model.html (the ops of a
  pasted DOM: PYb walks it, Y9 reads each tag, LYb the formats a node adds)
  and QYb, which keeps the ops the target supports (NYb, MYb, with the
  block tag conversions Ryb)."
  (:require [clojure.string :as str]
            [editor.core.model.emoji :as emoji]))

(def ^:private skipped-tags
  "Original: tYb. Comments are skipped too (sYb)."
  #{:meta :style :svg})

(defn- tag-of [^js el] (keyword (str/lower-case (.-tagName el))))

(defn- skip?
  "Original: uYb."
  [^js node]
  (or (= 8 (.-nodeType node))
      (and (= 1 (.-nodeType node))
           (or (skipped-tags (tag-of node))
               (some-> (.getAttribute node "style") (str/includes? "mso-list:Ignore"))))))

(defn- style-value
  "The value of CSS property `prop` in `style`. Original: aYb."
  [style prop]
  (when (seq style)
    (second (re-find (re-pattern (str prop "\\s*:\\s*([^;]+?)\\s*(?:;|$)")) style))))

(defn- http-url?
  "Original: VZa (a URL with an http or https scheme)."
  [s]
  (try (contains? #{"http:" "https:"} (.-protocol (js/URL. s)))
       (catch :default _ false)))

(defn- link-href
  "Original: TZa."
  [href]
  (let [l (str/lower-case href)]
    (cond (or (str/starts-with? l "http://") (str/starts-with? l "https://")) href
          (str/starts-with? l "http:") (str "http://" (subs href 5))
          (str/starts-with? l "https:") (str "https://" (subs href 6))
          :else (str "http://" href))))

(defn- assoc-some [m & kvs]
  (reduce (fn [m [k v]] (cond-> m (some? v) (assoc k v))) m (partition 2 kvs)))

(defn- node-format
  "`ctx` with the formats element `el` adds (and the lists and code blocks
  it opens). Original: LYb with apply-format (IYb)."
  [ctx ^js el]
  (let [tag (tag-of el)
        style (.getAttribute el "style")
        weight (style-value style "font-weight")
        font-style (style-value style "font-style")
        decoration (style-value style "text-decoration")
        ctx (assoc-some ctx
                        :bold? (cond (#{"normal" "light" "lighter"} weight) false
                                     (#{"bold" "bolder" "600" "700" "800" "900"} weight) true
                                     (#{:b :strong} tag) true)
                        :italic? (cond (= "normal" font-style) false
                                       (#{"italic" "oblique"} font-style) true
                                       (#{:i :em} tag) true)
                        :strike? (cond (= "line-through" decoration) true
                                       (some? decoration) false
                                       (#{:del :s} tag) true)
                        :code? (when (= :code tag) true)
                        :link (when (= :a tag)
                                (let [href (.getAttribute el "href")]
                                  (when (and href (http-url? href)) (link-href href)))))]
    (case tag
      (:ol :ul) (-> (assoc ctx :parent-list tag)
                    (update :list-indent #(if % (inc %) 0)))
      :pre (assoc ctx :new-lines? true :code-block? true)
      ctx)))

(defn- text-ops
  "The ops of the text `s` under `ctx`: [:text leaves]. Original: AYb."
  [s ctx]
  (when (seq s)
    (let [href (or (:link ctx) (when (http-url? s) s))
          marks (cond-> []
                  href (conj [:a {:href href}])
                  (and (:code? ctx) (not (:code-block? ctx))) (conj :code)
                  (:strike? ctx) (conj :s)
                  (:italic? ctx) (conj :i)
                  (:bold? ctx) (conj :b))]
      [[:text [{:text s :marks marks}]]])))

(defn- split-keeping
  "`s` cut around the matches of `re`: the text before each one, the
  match, … and the rest. Original: fEa."
  [s re]
  (loop [out [] s s]
    (if-let [m (re-find re s)]
      (let [m (if (string? m) m (first m))
            i (.indexOf s m)]
        (recur (conj out (subs s 0 i) m) (subs s (+ i (count m)))))
      (conj out s))))

(def ^:private url-re #"https?://[-\w/.~:\\/?#\[\]@!$&'()*+,;=%]+")

(defn- node-text-ops
  "Original: the text node of form->ops (Y9). With `:emojis` the :shortcodes:
  of the text are emojis."
  [s ctx {:keys [emojis aliases]}]
  (let [s (if (:link ctx) s (emoji/replace-shortcodes s emojis aliases))
        ops-of (if (:new-lines? ctx)
                 (fn [s] (->> (str/split s #"\n") (mapcat #(text-ops % ctx)) (interpose [:enter]) vec))
                 (fn [s] (-> s
                             (str/replace #"(^\n+|\n+$)" "")
                             (str/replace #"\n" " ")
                             (str/replace #"­" "")
                             (str/replace #"[  ]" " ")
                             (text-ops ctx))))]
    (if (:link ctx)
      (ops-of s)
      (mapcat ops-of (split-keeping s url-re)))))

(defn- indent-of [^js el ctx]
  (if-let [level (some-> (.getAttribute el "data-aria-level") js/parseInt)]
    (when-not (js/isNaN level) (dec level))
    (:list-indent ctx)))

(defn- checkbox
  "The first checkbox inside `el`."
  [^js el]
  (.querySelector el "input[type=checkbox]"))

(defn- word-list-paragraph?
  "A paragraph of a list from Word: its class says so. Original: Y9 for :p
  (the MsoListParagraph class)."
  [^js el]
  (str/includes? (or (.getAttribute el "class") "") "MsoListParagraph"))

(defn- word-list-tag
  "The kind of list a Word paragraph is in: numbered when the number Word
  draws in front of it (the text of its span styled mso-list:Ignore) is one
  (digits or letters, then a dot or bracket), else bulleted. Original: mYb
  (with kYb)."
  [^js el]
  (let [spans (array-seq (.querySelectorAll el "span"))
        mark (first (filter #(= "mso-list:Ignore" (.getAttribute ^js % "style")) spans))
        texts (when mark (keep #(when (= 3 (.-nodeType ^js %)) (.-data ^js %)) (array-seq (.-childNodes mark))))]
    (if (some #(re-find #"(?i)[\da-z]+[.)]" %) texts) :ol :ul)))

(defn- word-list-indent
  "The indent of a Word paragraph: its level, from its mso-list style, less
  one. Original: Y9 for :p (vHm, /\\blevel(\\d+)\\b/)."
  [^js el]
  (when-let [level (some->> (style-value (.getAttribute el "style") "mso-list")
                            (re-find #"(?i)\blevel(\d+)\b") second js/parseInt)]
    (dec level)))

(defn- element-ops
  "The ops an element makes on its own (before its children's). Original:
  the tags of form->ops (Y9)."
  [^js el ctx]
  (case (tag-of el)
    :p (cond (word-list-paragraph? el)
             [[:block (assoc-some {:tag (word-list-tag el)} :indent (word-list-indent el))]]
             (not (:parent-list ctx)) [[:block {:tag :p}]])
    :div (when-not (:parent-list ctx) [[:block {:tag :p}]])
    :br [[:enter]]
    :h1 [[:block {:tag :h1}]]
    :h2 [[:block {:tag :h2}]]
    (:h3 :h4 :h5 :h6) [[:block {:tag :h3}]]
    :pre [[:block {:tag :code-block :syntax :auto}]]
    :li (let [box (checkbox el)]
          [[:block (cond-> {:tag (if box :checklist (:parent-list ctx :ul))}
                     (some? (indent-of el ctx)) (assoc :indent (indent-of el ctx))
                     box (assoc :checked? (.hasAttribute box "checked")))]])
    nil))

(defn- node-ops
  "Original: PYb."
  [^js node ctx opts]
  (if (= 3 (.-nodeType node))
    (node-text-ops (.-wholeText node) ctx opts)
    (let [ctx (node-format ctx node)]
      (concat (element-ops node ctx)
              (mapcat #(node-ops % ctx opts) (remove skip? (array-seq (.-childNodes node))))))))

(defn- ops->blocks
  "The blocks the ops make: [{:tag :indent :checked? :leaves}]. Text before
  the first block (and after an enter in it) has no :tag: it goes where
  the selection is. An enter starts a block like the one it ends. The
  first block is the one merged into the block at the selection (the
  original turns a leading insert-block op into merge-block)."
  [ops]
  (reduce (fn [blocks [op arg]]
            (let [blocks (if (and (empty? blocks) (not= :block op)) [{:leaves []}] blocks)]
              (case op
                :block (conj blocks (assoc arg :leaves []))
                :enter (conj blocks (-> (peek blocks) (dissoc :checked?) (assoc :leaves [])))
                :text (update-in blocks [(dec (count blocks)) :leaves] into arg))))
          [] ops))

;; ---------------------------------------------------------------------------
;; What the target supports

(def ^:private tag-conversions
  "The tags a block falls back to, nearest first, when its own isn't
  supported. Original: block-tag-conversions (Ryb: lists to the other list
  and a paragraph, headings to the next level up, the rest to a paragraph)."
  {:ul [:ol :p] :ol [:ul :p] :checklist [:ul :p]
   :title [:h1 :p] :h1 [:p] :h2 [:h1 :p] :h3 [:h2 :h1 :p]})

(defn- supported-tag
  "The tag block `tag` is kept as when the target supports `supported` (nil:
  everything), or nil when it has no tag for it. Original: NYb."
  [tag supported]
  (cond (nil? supported) tag
        (contains? supported tag) tag
        :else (some #(when (contains? supported %) %) (get tag-conversions tag [:p]))))

(defn- supported-block
  "`block` as the target keeps it: its tag converted, the indent and
  checkbox that tag has no use for gone; nil when the target keeps none."
  [{:keys [tag] :as block} supported]
  (if (nil? tag)
    block
    (let [kept (supported-tag tag supported)]
      (cond (nil? kept) nil
            (= kept tag) block
            :else (cond-> (assoc block :tag kept)
                    (not (#{:ul :ol :checklist} kept)) (dissoc :indent :checked? :syntax))))))

(defn- restrict-marks
  "`leaves` with the marks the target doesn't support taken off. Original: MYb."
  [leaves supported]
  (if (nil? supported)
    leaves
    (mapv (fn [leaf]
            (update leaf :marks (fn [ms] (filterv #(contains? supported (if (vector? %) (first %) %)) ms))))
          leaves)))

(defn restrict
  "The blocks the target supports (`opts`: :block-tags and :inline-tags, nil
  for all): a block it has no tag for goes, its text joining the block
  before it; one with a quote or callout level loses it when it has no quotes
  or callouts (:quote and :callout among its block tags). Original: QYb over
  the ops (NYb)."
  [blocks {:keys [block-tags inline-tags]}]
  (if (and (nil? block-tags) (nil? inline-tags))
    blocks
    (reduce (fn [out block]
              (let [block (-> (update block :leaves restrict-marks inline-tags)
                              (cond-> (and block-tags (pos? (:quote-level block 0)) (not (contains? block-tags :quote)))
                                (assoc :quote-level 0))
                              (cond-> (and block-tags (pos? (:callout-level block 0)) (not (contains? block-tags :callout)))
                                (assoc :callout-level 0)))]
                (if-let [kept (supported-block block block-tags)]
                  (conj out kept)
                  (if (seq out)
                    (conj (pop out) (update (peek out) :leaves into (:leaves block)))
                    (conj out (dissoc block :tag))))))
            [] blocks)))

(defn parse-blocks
  "The blocks of pasted HTML `html` (see ops->blocks), or nil when it holds
  none. `opts`: :block-tags and :inline-tags, the sets of tags the target
  supports (nil: all), and :emojis and :aliases, the emoji data that
  :shortcodes: are read with. Original: QYb over o4b."
  ([html] (parse-blocks html nil))
  ([html opts]
   (let [doc (.parseFromString (js/DOMParser.) html "text/html")
         blocks (-> (->> (array-seq (.. doc -body -childNodes))
                         (remove skip?)
                         (mapcat #(node-ops % {} opts))
                         ops->blocks)
                    (restrict opts))]
     (when (some #(or (:tag %) (seq (:leaves %))) blocks)
       blocks))))
