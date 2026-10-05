(ns editor.core.model.ser.mrkdwn
  "Reading pasted markdown into blocks: list items, checklist items and
  paragraphs, with bold, italic, strikethrough, inline code and links.
  Headings and quotes become paragraphs (a board object's text has
  neither). Original: the markdown paste of editor.core.model.ser (p0b)."
  (:require [clojure.string]))

(def ^:private inline-re
  #"(\*\*|__)(.+?)\1|~~(.+?)~~|`([^`]+)`|\[([^\]]+)\]\(([^)\s]+)\)|(\*|_)(.+?)\7")

(defn inline-leaves
  "The runs of markdown `s`: [{:text :marks}], the marks in `marks` and
  those the markdown adds inside them."
  [s marks]
  (loop [out [] s s]
    (if-let [m (re-find inline-re s)]
      (let [[whole _ bold strike code link-text href _ italic] m
            i (.indexOf s whole)
            before (subs s 0 i)
            inner (cond bold (inline-leaves bold (conj marks :b))
                        strike (inline-leaves strike (conj marks :s))
                        code [{:text code :marks (conj marks :code)}]
                        link-text (inline-leaves link-text (conj marks [:a {:href href}]))
                        italic (inline-leaves italic (conj marks :i)))]
        (recur (-> out
                   (cond-> (seq before) (conj {:text before :marks marks}))
                   (into inner))
               (subs s (+ i (count whole)))))
      (cond-> out (seq s) (conj {:text s :marks marks})))))

(defn- block-of
  "A line of markdown as a block: {:tag :indent :checked? :text}."
  [line]
  (let [spaces (count (re-find #"^\s*" line))
        indent (quot spaces 4)]
    (if-let [[_ mark text] (re-find #"^\s*[-*+] \[( |x|X)\] (.*)$" line)]
      {:tag :checklist :indent indent :checked? (not= " " mark) :text text}
      (if-let [[_ text] (re-find #"^\s*[-*+] (.*)$" line)]
        {:tag :ul :indent indent :text text}
        (if-let [[_ text] (re-find #"^\s*\d+[.)] (.*)$" line)]
          {:tag :ol :indent indent :text text}
          (if-let [[_ text] (re-find #"^#{1,6} (.*)$" line)]
            {:tag :p :indent 0 :text text}
            (if-let [[_ text] (re-find #"^>\s?(.*)$" line)]
              {:tag :p :indent 0 :text text}
              {:tag :p :indent 0 :text line})))))))

(defn parse-blocks
  "The blocks of pasted markdown `text`, one per line: [{:tag :indent
  :checked? :leaves}] (leaves without marks of their own)."
  [text]
  (for [line (clojure.string/split (clojure.string/replace text #"\r\n?" "\n") #"\n" -1)
        :let [{:keys [text] :as b} (block-of line)]]
    (-> b (dissoc :text) (assoc :quote-level 0 :callout-level 0 :leaves (inline-leaves text [])))))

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
