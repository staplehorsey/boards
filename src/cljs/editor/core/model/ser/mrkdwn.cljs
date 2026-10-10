(ns editor.core.model.ser.mrkdwn
  "Reading pasted markdown into blocks: list items, checklist items and
  paragraphs, with bold, italic, strikethrough, inline code and links. With
  :structure? headings (# is a heading 1, ## 2, the rest 3), quotes (a
  :quote-level) and fenced code are read as such; without, headings and
  quotes are paragraphs (a board's own paste of text). The editor keeps what
  its target supports (editor.core.model.html/restrict). Original: the
  markdown paste of editor.core.model.ser (p0b)."
  (:require [clojure.string]))

(def ^:private inline-re
  #"(\*\*|__)(.+?)\1|~~(.+?)~~|`([^`]+)`|\[([^\]]+)\]\(([^)\s]+)\)|(\*|_)(.+?)\7|<u>(.+?)</u>")

(defn- protect
  "`text` with each backslash-escaped sign (the writer's, editor.core.model.ser.markdown/escape-text)
  stood for by a private character, which `restore` turns into the sign."
  [text]
  (clojure.string/replace text #"\\([\\*_`\[\]~#>+\-.)])"
                          (fn [[_ c]] (js/String.fromCharCode (+ 0xE100 (.charCodeAt c 0))))))

(defn- restore [text]
  (clojure.string/replace text #"[\uE100-\uE1FF]" (fn [c] (js/String.fromCharCode (- (.charCodeAt c 0) 0xE100)))))

(defn inline-leaves
  "The runs of markdown `s`: [{:text :marks}], the marks in `marks` and
  those the markdown adds inside them."
  [s marks]
  (loop [out [] s s]
    (if-let [m (re-find inline-re s)]
      (let [[whole _ bold strike code link-text href _ italic underline] m
            i (.indexOf s whole)
            before (subs s 0 i)
            inner (cond bold (inline-leaves bold (conj marks :b))
                        strike (inline-leaves strike (conj marks :s))
                        code [{:text code :marks (conj marks :code)}]
                        link-text (inline-leaves link-text (conj marks [:a {:href href}]))
                        italic (inline-leaves italic (conj marks :i))
                        underline (inline-leaves underline (conj marks :u)))]
        (recur (-> out
                   (cond-> (seq before) (conj {:text before :marks marks}))
                   (into inner))
               (subs s (+ i (count whole)))))
      (cond-> out (seq s) (conj {:text s :marks marks})))))

(defn- block-of
  "A line of markdown as a block: {:tag :indent :checked? :text}; with
  `structure?` also headings and quotes."
  [line structure?]
  (let [spaces (count (re-find #"^\s*" line))
        indent (quot spaces 4)]
    (if-let [[_ mark text] (re-find #"^\s*[-*+] \[( |x|X)\] (.*)$" line)]
      {:tag :checklist :indent indent :checked? (not= " " mark) :text text}
      (if-let [[_ text] (re-find #"^\s*[-*+] (.*)$" line)]
        {:tag :ul :indent indent :text text}
        (if-let [[_ text] (re-find #"^\s*\d+[.)] (.*)$" line)]
          {:tag :ol :indent indent :text text}
          (if-let [[_ hashes text] (re-find #"^(#{1,6}) (.*)$" line)]
            (if structure?
              {:tag ({1 :h1 2 :h2} (count hashes) :h3) :indent 0 :text text}
              {:tag :p :indent 0 :text text})
            ;; (Each > is a level of quote. Original: GVb.)
            (if-let [[_ marks text] (re-find #"^(>+)\s?(.*)$" line)]
              (cond-> {:tag :p :indent 0 :text text} structure? (assoc :quote-level (count marks)))
              {:tag :p :indent 0 :text line})))))))

(defn- code-line [text syntax]
  {:tag :code-block :indent 0 :syntax syntax :quote-level 0 :callout-level 0
   :leaves (if (seq text) [{:text text :marks []}] [])})

(defn parse-blocks
  "The blocks of pasted markdown `text`, one per line: [{:tag :indent
  :checked? :leaves}] (leaves without marks of their own). `opts`:
  :structure? reads headings, quotes and fenced code; :skip-empty? makes no block of an empty line
  (outside fenced code), as a paste into an editor does (original: FVb, a blank line is none)."
  ([text] (parse-blocks text nil))
  ([text {:keys [structure? skip-empty?]}]
   (loop [out [] lines (clojure.string/split (clojure.string/replace text #"\r\n?" "\n") #"\n" -1) fence nil]
     (if-let [line (first lines)]
       (cond
         ;; A line of fenced code is a code block; the fence lines make none.
         (and structure? fence (re-find #"^\s*```\s*$" line)) (recur out (rest lines) nil)
         (and structure? fence) (recur (conj out (code-line line (:syntax fence))) (rest lines) fence)
         (and structure? (re-find #"^\s*```" line))
         (let [lang (not-empty (clojure.string/trim (clojure.string/replace line #"^\s*```" "")))]
           (recur out (rest lines) {:syntax (if lang (keyword (clojure.string/lower-case lang)) :auto)}))
         (and skip-empty? (clojure.string/blank? line)) (recur out (rest lines) fence)
         ;; A rule is a divider.
         (and structure? (re-find #"^\s*(?:[-*_]\s*){3,}$" line))
         (recur (conj out {:tag :divider :indent 0 :quote-level 0 :callout-level 0 :leaves []}) (rest lines) fence)
         :else
         (let [{:keys [text quote-level] :as b} (block-of (protect line) structure?)]
           (recur (conj out (-> b (dissoc :text)
                                (assoc :quote-level (or quote-level 0) :callout-level 0
                                       :leaves (mapv #(update % :text restore) (inline-leaves text [])))))
                  (rest lines) fence)))
       out))))

(def ^:private table-line #"^\s*\|(.+\|)+\s*$")
(def ^:private table-rule #"^\s*\|(\s*:?-+:?\s*\|)+\s*$")

(defn- table-cells
  "The cells of a line of a markdown table, their text trimmed (an escaped bar is a bar)."
  [line]
  (let [inner (-> (clojure.string/trim line) (subs 1) (clojure.string/replace #"\|\s*$" ""))]
    (mapv #(clojure.string/trim (clojure.string/replace % "\u0000" "|"))
          (clojure.string/split (clojure.string/replace inner "\\|" "\u0000") #"\|" -1))))

(defn table
  "The rows of `text` when it is all a markdown table (a head, its rule, then rows): [[cell-leaves]],
  the rule left out; else nil. Original: the table lines of the markdown paste (JVb)."
  [text]
  (let [lines (remove clojure.string/blank? (clojure.string/split (clojure.string/replace text #"\r\n?" "\n") #"\n"))]
    (when (and (>= (count lines) 2) (every? #(re-find table-line %) lines) (re-find table-rule (second lines)))
      (let [rows (map table-cells (cons (first lines) (drop 2 lines)))
            width (count (first rows))]
        (vec (for [r rows]
               (vec (for [i (range width)]
                      (mapv #(update % :text restore) (inline-leaves (protect (get r i "")) []))))))))))

(def ^:private markdown-hint #"(?m)[#*_`>|~\[]|^- |^ {0,3}-{3}|^\d+\. ")

(def ^:private strong-markdown
  "Any one of these means the text is markdown. Original: UVb."
  [#"(?m)^#{1,3} " #"(?m)^```" #"(?m)^- \[[xX ]\] " #"(?m)^ {0,3}(?:[-*_]\s*){3,}$"
   #"!\[[^\]]*\]\([^)]+\)" #"\[.+?\]\(https?://.+?\)" #"(?m)^\|(\s*:?-+:?\s*\|)+\s*$"])

(def ^:private weak-markdown
  "Two of these mean it. Original: VVb."
  [#"\*\*.+?\*\*" #"__.+?__" #"(?:^|[^*])\*[^*\s].+?\*(?!\*)" #"(?:^|[^_])_[^_\s].+?_(?!_)"
   #"(?m)^[*-] \S" #"(?m)^> " #"(?m)^\d+\. "])

(defn markdown-text?
  "Whether the plain text of a paste reads as markdown (so it is pasted as
  such, not its HTML). Original: XVb."
  [text]
  (boolean
    (and (re-find markdown-hint text)
         (or (some #(re-find % text) strong-markdown)
             (<= 2 (count (take 2 (filter #(re-find % text) weak-markdown))))))))
