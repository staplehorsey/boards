(ns editor.core.model.html
  "Reading pasted HTML into blocks: paragraphs, lists (with their nesting
  and checkboxes) and text with bold, italic, strikethrough, code and
  links. Headings and code blocks become paragraphs (a board object's text
  has neither). Original: editor.core.model.html (the ops of a pasted DOM:
  PYb walks it, Y9 reads each tag, LYb the formats a node adds) and QYb,
  which keeps the ops the target supports.
  TODO(port): Word's lists (MsoListParagraph), emoji shortcodes in the
  text (KXb), and the marks and inline tags each object type supports
  (the supported-tags of its config)."
  (:require [clojure.string :as str]))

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
  "Original: the text node of form->ops (Y9)."
  [s ctx]
  (let [ops-of (if (:new-lines? ctx)
                 (fn [s] (->> (str/split s #"\n") (mapcat #(text-ops % ctx)) (interpose [:enter]) vec))
                 (fn [s] (-> s
                             (str/replace #"(^\n+|\n+$)" "")
                             (str/replace #"\n" " ")
                             (str/replace #"­" "")
                             (str/replace #"[  ]" " ")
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

(defn- element-ops
  "The ops an element makes on its own (before its children's). Original:
  the tags of form->ops (Y9)."
  [^js el ctx]
  (case (tag-of el)
    :p (when-not (:parent-list ctx) [[:block {:tag :p}]])
    :div (when-not (:parent-list ctx) [[:block {:tag :p}]])
    :br [[:enter]]
    (:h1 :h2 :h3 :h4 :h5 :h6) [[:block {:tag :p}]]
    :pre [[:block {:tag :p}]]
    :li (let [box (checkbox el)]
          [[:block (cond-> {:tag (if box :checklist (:parent-list ctx :ul))}
                     (some? (indent-of el ctx)) (assoc :indent (indent-of el ctx))
                     box (assoc :checked? (.hasAttribute box "checked")))]])
    nil))

(defn- node-ops
  "Original: PYb."
  [^js node ctx]
  (if (= 3 (.-nodeType node))
    (node-text-ops (.-wholeText node) ctx)
    (let [ctx (node-format ctx node)]
      (concat (element-ops node ctx)
              (mapcat #(node-ops % ctx) (remove skip? (array-seq (.-childNodes node))))))))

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

(defn parse-blocks
  "The blocks of pasted HTML `html` (see ops->blocks), or nil when it holds
  none. Original: QYb over o4b."
  [html]
  (let [doc (.parseFromString (js/DOMParser.) html "text/html")
        blocks (->> (array-seq (.. doc -body -childNodes))
                    (remove skip?)
                    (mapcat #(node-ops % {}))
                    ops->blocks)]
    (when (some #(or (:tag %) (seq (:leaves %))) blocks)
      blocks)))
