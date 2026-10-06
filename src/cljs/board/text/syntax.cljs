(ns board.text.syntax
  "Syntax highlighting of code blocks. The original's own highlighter
  (src/recovered/shiki.js: vscode-textmate with oniguruma wasm and the
  TextMate grammars, highlight.js picking the language of `:auto` blocks) is
  extracted by tools/extract-shiki.mjs into public/s/shiki.js, which this
  loads when the first code block is laid out. Original:
  editor.code-block.syntax.state (code-group-highlighting, highlighter-loaded?)
  and the tokenizer of the shiki module (yjo)."
  (:require [uni.flow :as flow]))

(defonce ^:private status (atom nil))
(defonce ^:private cache (atom {}))

(defn- load-script! [url]
  (js/Promise. (fn [resolve reject]
                 (let [script (.createElement js/document "script")]
                   (set! (.-src script) url)
                   (set! (.-onload script) resolve)
                   (set! (.-onerror script) #(reject (js/Error. (str "Unable to load " url))))
                   (.appendChild (.-head js/document) script)))))

(defn- start-loading! []
  (reset! status :loading)
  (-> (load-script! "/s/shiki.js")
      (.then #(.load ^js (.-boardsShiki js/globalThis)))
      (.then (fn [_]
               (reset! status :ready)
               (reset! cache {})
               ;; Objects with code blocks are drawn again, now highlighted.
               (flow/dispatch (keyword "board.text.state" "rerender-code-blocks"))))
      (.catch (fn [e]
                (reset! status :failed)
                (js/console.error "Unable to load the syntax highlighter" e)))))

(defn tokens
  "The tokens of each line of `text` (set in `syntax`, :auto to be guessed):
  [[{:start :end :color :bold? :italic?}]], :color being the category's color
  token name (\"color-prs-symbol\"); nil until the highlighter is loaded, or
  when no language fits. Original: yjo."
  [text syntax]
  (when (exists? js/document)
    (case @status
      :ready (let [k [text syntax]]
               (if (contains? @cache k)
                 (get @cache k)
                 (let [r (try (some-> (.tokenize ^js (.-boardsShiki js/globalThis) text (name (or syntax :auto)))
                                      (js->clj :keywordize-keys true))
                              (catch :default _ nil))]
                   (swap! cache assoc k r)
                   r)))
      nil (do (start-loading!) nil)
      nil)))
