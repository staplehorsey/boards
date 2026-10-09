(ns editor.core.model.ser.markdown
  "Writing blocks as Markdown, for Copy as Markdown. The reading side is
  editor.core.model.ser.mrkdwn. Original: the markdown serializer of
  editor.core.model.ser (vEb with tEb and the block methods, main.js:195356-195400):
  one line per block, indented four spaces for each level of its indent,
  with the marker of its kind; marks wrap the text they cover."
  (:require [clojure.string :as str]))

(defn escape-text
  "`text` with the signs Markdown would read as formatting written after a backslash, so that it
  reads back as it is: \\ * _ ` [ ] ~."
  [text]
  (str/replace text #"([\\*_`\[\]~])" "\\$1"))

(defn- escape-line-start
  "A line's text with a backslash before what would start a heading, quote, list item or rule."
  [text]
  (cond (re-find #"^(#{1,6} |[-+] |> |(?:[-*_]\s*){3,}$)" text) (str "\\" text)
        (re-find #"^\d+[.)] " text) (str/replace text #"^(\d+)([.)])" "$1\\$2")
        :else text))

(defn- mark-key [m] (if (vector? m) (first m) m))

(defn- opening [m]
  (case (mark-key m)
    :b "**" :i "*" :s "~~" :code "`" :highlight "==" :a "[" :u "<u>"
    ""))

(defn- closing [m]
  (case (mark-key m)
    :b "**" :i "*" :s "~~" :code "`" :highlight "==" :a (str "](" (get (second m) :href "") ")") :u "</u>"
    ""))

(defn- markable? [m] (#{:b :i :s :code :highlight :a :u} (mark-key m)))

(defn leaves->markdown
  "The markdown of `leaves` ([{:text :marks}], marks outermost first): a mark
  opens where its text starts and closes where it stops."
  [leaves]
  (let [step (fn [[out open] {:keys [text marks]}]
               (let [marks (filterv markable? marks)
                     k (count (take-while true? (map = open marks)))
                     closes (apply str (map closing (reverse (subvec open k))))
                     opens (apply str (map opening (subvec marks k)))]
                 [(str out closes opens (if (some #(= :code (mark-key %)) marks) text (escape-text text))) marks]))
        [out open] (reduce step ["" []] leaves)]
    (str out (apply str (map closing (reverse open))))))

(defn- block-text [{:keys [leaves]}] (escape-line-start (leaves->markdown leaves)))

(defn blocks->markdown
  "The markdown of `blocks` ([{:tag :indent :checked? :quote-level
  :callout-level :syntax :leaves}]), a line for each, joined by newlines.
  A numbered item counts from 1 among those of its level that follow each
  other. Original: vEb."
  [blocks]
  (let [lines
        (loop [out [] bs (seq blocks) counters {}]
          (if-let [{:keys [tag indent] :as b} (first bs)]
            (if (= :code-block tag)
              ;; A run of code blocks is one fenced block, its lines as they are. Original: the
              ;; group of tEb.
              (let [run (take-while #(= :code-block (:tag %)) bs)
                    syntax (:syntax b)
                    quote (apply str (repeat (+ (:quote-level b 0) (:callout-level b 0)) "> "))]
                (recur (conj out (str quote "```" (when (and syntax (not= :auto syntax)) (name syntax)) "\n"
                                      (str/join "\n" (map #(apply str (map :text (:leaves %))) run)) "\n```"))
                       (seq (drop (count run) bs)) {}))
              (let [indent (or indent 0)
                  pad (apply str (repeat (* 4 indent) " "))
                  quote (apply str (repeat (+ (:quote-level b 0) (:callout-level b 0)) "> "))
                  text (block-text b)
                  ;; Counters of deeper levels start again, and so do those of a
                  ;; level whose run another kind of block broke.
                  counters (cond-> (into {} (filter (fn [[lvl _]] (<= lvl indent))) counters)
                             (not= :ol tag) (dissoc indent))
                  n (inc (get counters indent 0))
                  line (case tag
                         (:title) (str "# " text)
                         :h1 (str "# " text)
                         :h2 (str "## " text)
                         :h3 (str "### " text)
                         :ul (str pad "- " text)
                         :ol (str pad n ". " text)
                         :checklist (str pad "- [" (if (:checked? b) "x" " ") "] " text)
                         :togglelist (str pad "- " text)
                         :divider "---"
                         (str pad text))]
              (recur (conj out (str quote line)) (next bs) (cond-> counters (= :ol tag) (assoc indent n)))))
            out))]
    (str/join "\n" lines)))
