(ns board.editor.views
  "The text editor over the object being edited: a contenteditable laid over
  the object's text, in the object layer of the viewport. Typing goes through
  the editor input events (editor.core.views.input), which save the object;
  the canvas leaves the text of the object being edited to the editor, which
  shows it, with its own synthetic caret. Original: the fresh editor (VQg, main.js:310348) and the
  editor view ($W.lkg).
  The blocks and the caret are measured from the DOM into the editor's
  dimensions after each edit, with the font metrics of the hidden samples
  of each block type (the :block-metrics of the dims, read from the metrics
  list). The editor draws no keyboard mode of its own: its keys are those of
  its plugins (editor.plugin.behavior) and the board's modes stay entered."
  (:require [board.object.model :refer [object-type]]
            [board.attachment.model :as attachment-model]
            [board.editor.state :as editor]
            [board.input.state]
            [common.table.editor.state]
            [board.mindmap.state]
            [board.object.render :as render]
            [board.text.layout :as layout]
            [board.text.state :as text-state]
            [board.viewport.state :as viewport]
            [red.color]
            [theme.state.token]
            [editor.core.state.dimensions :as dimensions]
            [editor.core.state.focus]
            [editor.core.state.input]
            [editor.core.state.hover]
            [editor.plugin.hooks :as hooks]
            [editor.ref.preview.state]
            [editor.selection.dom :as selection-dom]
            [editor.slash.state]
            [red.keyboard]
            [search.state.combined-menu]
            [editor.spelling.state]
            [editor.core.views.input :as input]
            [app.api :as api]
            [board.contextbar.freeze :as bar-freeze]
            [editor.link.search :as search]
            [editor.link.state :as link-state]
            [editor.plugin.behavior :as behavior]
            [editor.nest.views :as nest-views]
            [editor.plugin.views :as plugin-views]
            [editor.ref.plugins.display-as-menu.state :as display-as-state]
            [editor.ref.plugins.display-as-menu.views :as display-as-views]
            [editor.ref.plugins.search-menu.state :as search-state]
            [editor.ref.plugins.search-menu.views :as search-views]
            [editor.a11y.views :as a11y-views]
            [editor.block-button.views :as block-button]
            [editor.callout.state :as callout-state]
            [editor.callout.views :as callout-views]
            [editor.embed.views :as embed-views]
            [editor.image.views :as image-views]
            [page.search.state]
            [page.search.views :as page-search-views]
            [editor.link.bubble.state :as link-bubble-state]
            [editor.multiplayer.views :as doc-presence]
            [editor.link.bubble.views :as link-bubble-views]
            [editor.block-menu.state]
            [editor.block-menu.views :as block-menu-views]
            [editor.reorder.views :as reorder-views]
            [editor.slash.views :as slash-views]
            [editor.toggle.state]
            [editor.spelling.hover-menu.views :as spell-menu]
            [editor.core.state.indent]
            [common.clipboard.state]
            [editor.core.state.clipboard :as clipboard]
            [editor.core.state.undo]
            [editor.core.state.upd]
            [editor.link.plugin.insert-link.state]
            [common.icon]
            [common.reactions.state.emoji]
            [editor.selection.move :as move]
            [editor.selection.state]
            [editor.core.model.nodes :as nodes]
            [editor.blockument.comment.state]
            [board.plan.note.editor.state.text-options]
            [task.state.text-options.full-screen]
            [page.text-options.state]
            [page.zen-mode.state]
            [items.state]
            [theme.model]
            [theme.state]
            [red.react :as react]
            ["react-dom" :as react-dom]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private interactive-class (str (gensym "interactive")))
(def ^:private interactive-dom-class (str (gensym "interactive-dom")))
(def ^:private content-class (str (gensym "content")))
(def ^:private block-class (str (gensym "block")))
(def ^:private p-class (str (gensym "p")))
(def ^:private drop-zone-class (str (gensym "drop-zone")))
(def ^:private placeholder-class (str (gensym "placeholder")))
(def ^:private ph-cursor-start-class (str (gensym "ph-cursor-start")))
(def ^:private cursor-class (str (gensym "cursor")))
(def ^:private display-cursor-class (str (gensym "display-cursor")))
(def ^:private metrics-classes
  "Original: the block type classes measured by the metrics list (main.js:228500)."
  (into {} (for [k [:ul :ol :checklist :h1 :h2 :h3 :code-block :quote-block :callout :togglelist]] [k (str (gensym (name k)))])))
(defonce ^{:doc "The doc page's selection bar (editor.selection.plugin.contextbar.formatting.views/bar),
  which registers itself: its controls are in the context bar's namespaces,
  which need this one."}
  page-selection-bar
  (atom nil))

(defonce ^{:doc "The view of a doc's table block ((fn [attrs block]); page.table.views), which
  registers itself: it draws the table with the table engine's chrome, which needs this namespace."}
  table-block-view
  (atom nil))

(def text-style
  "Font and padding of an object's text box (the multimethod of
  board.editor.state; the object types' namespaces add their methods here)."
  editor/text-style)

(defmulti block-box
  "Where a block of `object` sits in the editor, as {:left :top :width :height}
  from the editor's corner, for an object that places each block itself (the
  options of tabs, checkboxes and dropdowns); nil for the flow of lines.
  Original: the editor lays a component's blocks out at their :text-rect."
  (fn [object _block] (object-type object)))

(defmethod block-box :default [_ _] nil)

(defmulti editor-rect
  "The board rect the editor covers."
  object-type)

(defmethod editor-rect :default [object] (get-in object [:data :rect]))

(defmethod editor-rect :connector [object]
  ;; The label grown by its padding; around the text anchor while it is
  ;; empty, as wide as the placeholder. Original: U5 for :connector.
  (let [{:keys [x y width height]}
        (or (get-in object [:data :text-rect])
            (let [{ax :x ay :y} (get-in object [:data :text-anchor])
                  w (js/Math.ceil (layout/measure "Add text" 18))
                  h (layout/line-height 18)]
              {:x (- ax (/ w 2)) :y (- ay (/ h 2)) :width w :height h}))]
    {:x (- x 4) :y (- y 2) :width (+ width 8) :height (+ height 4)}))

(defn- px [n] (str n "px"))

(defn- dom-position
  "[block-id offset] of the DOM point (`node`, `offset`) inside `content`.
  A point between blocks (the whole text selected) is at the start of the
  block after it, or the end of the last one."
  [^js content ^js node offset]
  (when (and node (.contains content node))
    (let [el (if (= 3 (.-nodeType node)) (.-parentElement node) node)
          block (some-> el (.closest "[data-block-id]"))]
      (if (and block (.contains content block))
        (let [range (js/document.createRange)
              placeholder? (.querySelector block "[style*=--placeholder-content]")]
          (.selectNodeContents range block)
          (.setEnd range node offset)
          [(uuid (.getAttribute block "data-block-id")) (if placeholder? 0 (count (.toString range)))])
        (let [blocks (array-seq (.querySelectorAll content "[data-block-id]"))
              range (js/document.createRange)]
          (.setStart range node offset)
          (if-let [b (first (filter #(>= (.comparePoint range % 0) 0) blocks))]
            [(uuid (.getAttribute b "data-block-id")) 0]
            (when-let [b (last blocks)]
              (let [r (js/document.createRange)]
                (.selectNodeContents r b)
                [(uuid (.getAttribute b "data-block-id"))
                 (if (.querySelector b "[style*=--placeholder-content]") 0 (count (.toString r)))]))))))))

(defn- dom-selection
  "[anchor focus] of the DOM selection inside `content`."
  [^js content]
  (let [sel (js/window.getSelection)]
    ;; (No content: the editor is being taken down, its DOM gone before its effects are
    ;; cleaned up, and what they dispatch may read the selection: remote items applied
    ;; then keep it, items.realtime.state/keep-selection. It has none.)
    (when (and content sel (pos? (.-rangeCount sel)))
      (let [a (dom-position content (.-anchorNode sel) (.-anchorOffset sel))
            f (dom-position content (.-focusNode sel) (.-focusOffset sel))]
        (when (and a f) [a f])))))

(defn- dom-point
  "The DOM point at `offset` in block `block-id`."
  [^js content [block-id offset]]
  (when-let [block (.querySelector content (str "[data-block-id=\"" block-id "\"]"))]
    (let [walker (js/document.createTreeWalker block js/NodeFilter.SHOW_TEXT)]
      (loop [remaining offset last-node nil]
        (if-let [node (.nextNode walker)]
          (let [len (.-length (.-data node))]
            (if (<= remaining len)
              [node remaining]
              (recur (- remaining len) node)))
          (if last-node [last-node (.-length (.-data last-node))] [block 0]))))))

(defonce ^{:private true :doc "What is typed after an object is placed, before its editor has the
  keyboard: {:id the object, :text the characters}. Placing ends on the release and the
  editor mounts on the next render; keys typed in between would otherwise reach the board
  (as shortcuts: the r of \"remote\" picks the rectangle). The editor types them in as it
  takes the keyboard."}
  early-keys (atom nil))

(declare content-els)

(defonce ^:private early-key-listener
  (.addEventListener
   js/window "keydown"
   (fn [^js e]
     (let [id (get-in @flow/app-db [:board.input.state/root :input-object-id])
           active js/document.activeElement]
       ;; (Only while the editor of the object is still to mount.)
       (when (and id (not (contains? @content-els id)) (= 1 (count (.-key e))) (not (.-ctrlKey e)) (not (.-metaKey e)) (not (.-altKey e))
                  (not (some-> active .-isContentEditable))
                  (not (#{"INPUT" "TEXTAREA" "SELECT"} (some-> active .-tagName))))
         (.preventDefault e)
         (.stopImmediatePropagation e)
         (swap! early-keys (fn [{pid :id text :text}] {:id id :text (str (when (= pid id) text) (.-key e))})))))
   true))

(defn- type-early-keys!
  "Types what came before the editor of `object-id` had the keyboard, with `insert!`."
  [object-id insert!]
  (let [{:keys [id text]} @early-keys]
    (when (= id object-id)
      (reset! early-keys nil)
      (when (seq text) (insert! text)))))

(defn- place-caret!
  "Puts the DOM selection at `pos`: [block-id offset], or {:anchor :focus}."
  [^js content pos]
  (let [{:keys [anchor focus]} (if (map? pos) pos {:anchor pos :focus pos})
        a (dom-point content anchor)
        f (dom-point content focus)]
    (when (and a f)
      (.setBaseAndExtent (js/window.getSelection) (first a) (second a) (first f) (second f)))))

(defn- last-position
  "The end of the object's text. In a new doc, which has no text yet, it is the
  title it starts with."
  [object]
  (let [blocks (sort-by (comp str :idx val) (get-in object [:data :content]))]
    (if (and (= :page (get-in object [:data :object-type])) (every? (comp empty? layout/block-text val) blocks))
      (when-let [[id _] (first blocks)] [id 0])
      (when-let [[id block] (last blocks)]
        [id (count (layout/block-text block))]))))

(defn- caret-rect
  "The board rect of the edited text (its caret's when that can't be measured)."
  [object]
  (get-in object [:data :text-rect]))

(defn- caret-board-rect
  "The board rect of the caret (the selection's focus) as drawn, or nil."
  [vk]
  (let [sel (js/getSelection)]
    (when (and sel (pos? (.-rangeCount sel)) (.-focusNode sel))
      (let [r (js/document.createRange)
            node (.-focusNode sel)]
        (.setStart r node (.-focusOffset sel))
        (.collapse r true)
        (let [^js cr (or (first (filter #(pos? (.-height %)) (array-seq (.getClientRects r))))
                         ;; (An empty line has no rect of its own: its element's.)
                         (let [el (if (= 1 (.-nodeType node)) node (.-parentElement node))]
                           (some-> el .getBoundingClientRect)))]
          (when (and cr (pos? (.-height cr)))
            (let [to-board #(flow/sub @flow/app-db :board.viewport.state/window->board-pos vk % :precise? true)
                  a (to-board {:x (.-left cr) :y (.-top cr)})
                  b (to-board {:x (.-left cr) :y (.-bottom cr)})]
              {:x (:x a) :y (:y a) :width 1 :height (max 1 (- (:y b) (:y a)))})))))))

(defn- scroll-to-caret!
  "Keeps the caret's line in view, once what was typed is drawn (the next frame): just that line,
  so a text taller than the view grows down with the caret instead of the view going back to its
  top. Original: scroll-to-cursor, on the editor's caret."
  [vk object]
  (js/requestAnimationFrame
   (fn []
     (flow/dispatch :editor.selection.state/scroll-to-cursor vk (or (caret-board-rect vk) (caret-rect object))))))

(defn- object-rect [vk object-id]
  (get-in @flow/app-db [:items (:file-id vk) :woc :items object-id :data :rect]))

(defonce ^{:private true :doc "Editor id -> its content element, for measuring."} content-els (atom {}))

(defn- local-rect
  "`r` (a client rect) in the coordinates of `base`."
  [^js base ^js r]
  (let [b (.getBoundingClientRect base)]
    {:x (- (.-left r) (.-left b)) :y (- (.-top r) (.-top b)) :width (.-width r) :height (.-height r)}))

(defn- point-rects
  "The rects (in the editor's coordinates) of the collapsed range at `node`
  and `offset`: the caret at one end of the selection."
  [^js el ^js node offset]
  (let [r (js/document.createRange)]
    (.setStart r node offset)
    (.collapse r true)
    (let [rects (array-seq (.getClientRects r))]
      (mapv #(local-rect el %) (if (seq rects) rects [(.getBoundingClientRect r)])))))

(defn- measure-samples
  "The font metrics of each block type from the hidden samples (a span reading
  \":ul metrics\" …) next to the editor's content `el`: {tag {:font-size :line-height :font-family :font-weight :height}}."
  [^js el]
  (when-let [^js box (.closest el "[data-wc=editor-interactive-content]")]
    (into {}
          (for [^js span (array-seq (.querySelectorAll box "[aria-hidden] > * > span"))
                :let [[_ k] (re-matches #":(\S+) metrics" (.-textContent span))
                      s (.-parentElement span)
                      cs (js/getComputedStyle s)]
                :when k]
            [(keyword k)
             {:font-size (js/parseFloat (.-fontSize cs)) :line-height (js/parseFloat (.-lineHeight cs))
              :font-family (.-fontFamily cs) :font-weight (.-fontWeight cs)
              :height (.-height (.getBoundingClientRect s))}]))))

(defn- measure-blocks
  "The rects of the blocks of the editor's content `el`, of its caret and of
  the selection, in the editor's coordinates, and how the focus reads and
  the editor is scaled. Original: the measures update-dims keeps
  (block rects, cursor rect, selection rects, cursor anchor and focus rects,
  content rect, orientation, scale)."
  [^js el]
  (when el
    (let [sel (js/window.getSelection)
          inside? (and sel (pos? (.-rangeCount sel)) (.contains el (.-anchorNode sel)) (.contains el (.-focusNode sel)))
          caret (when (and inside? (.-isCollapsed sel))
                  (let [rects (.getClientRects (.getRangeAt sel 0))]
                    (when (pos? (.-length rects)) (local-rect el (aget rects 0)))))
          focus-block (when inside? (some-> (.-focusNode sel) (as-> n (if (= 1 (.-nodeType n)) n (.-parentElement n))) (.closest "[data-block-id]")))
          width (.-offsetWidth el)]
      (cond-> {:block-rects (into {} (for [^js b (array-seq (.querySelectorAll el "[data-block-id]"))]
                                       [(uuid (.getAttribute b "data-block-id")) (local-rect el (.getBoundingClientRect b))]))
               :content-rect (local-rect el (.getBoundingClientRect el))
               :block-metrics (measure-samples el)
               :inner-content-width (.-clientWidth el)}
        (pos? width) (assoc :scale (/ (.-width (.getBoundingClientRect el)) width))
        caret (assoc :caret-rect caret)
        (and inside? (not (.-isCollapsed sel)))
        (assoc :selection-rects (mapv #(local-rect el %) (array-seq (.getClientRects (.getRangeAt sel 0)))))
        inside? (assoc :cursor-anchor-rects (point-rects el (.-anchorNode sel) (.-anchorOffset sel))
                       :cursor-focus-rects (point-rects el (.-focusNode sel) (.-focusOffset sel)))
        focus-block (assoc :measured-orientation (move/text-orientation (.-textContent focus-block)))))))

(defn- remeasure!
  "The editor re-measures after the edit when it resized the
  object. A text object's editor is as wide as its text (trailing spaces
  too), so every edit resizes it."
  [vk object-id rect-before]
  (let [r (object-rect vk object-id)
        object (get-in @flow/app-db [:items (:file-id vk) :woc :items object-id])]
    ;; (A frame's label grows with its name.)
    (when (or (not= r rect-before) (#{:text :frame} (object-type object)))
      (flow/dispatch :editor.core.state.dimensions/update-dims object-id
                     (assoc (measure-blocks (get @content-els object-id)) :editor-rect r)))))

(defn- pending-ref
  "An atom-like view of the selection waiting to be placed in editor `editor-id`, which the
  db keeps."
  [editor-id]
  (reify
    IDeref
    (-deref [_] (input/pending @flow/app-db editor-id))
    IReset
    ;; What waits to be placed is the selection from now on (the DOM's follows a moment later).
    (-reset! [_ v] (swap! flow/app-db
                          (fn [db]
                            (let [db (input/set-pending db editor-id v)
                                  [a f] (cond (map? v) [(:anchor v) (:focus v)] (vector? v) [v v])]
                              (if (and a f) (input/set-selection db editor-id a f) db))))
      v)))

(defn- selection-now
  "[anchor focus] of the editor's selection: the one the last edit left
  until it is rendered (the DOM selection lags behind it), else the DOM's."
  [content pending-caret]
  (if-let [p @pending-caret]
    (if (map? p) [(:anchor p) (:focus p)] [p p])
    (dom-selection content)))

(defn- reset-to-start?
  "Whether `now` ([anchor focus]) is the browser's reset of a selection, which takes both ends to the
  start of a block, and isn't `placed` (what was put in the DOM, {:anchor :focus})."
  [now placed]
  (and placed now
       (not= now [(:anchor placed) (:focus placed)])
       (every? (fn [pos] (and (vector? pos) (zero? (second pos)))) now)
       ;; (In the block it was in.)
       (= (first (:anchor placed)) (ffirst now))))

(defn- edited [vk object-id] (input/object @flow/app-db vk object-id))

(defn- caret-after!
  "Takes the caret the last edit left, and renders the edit straight away so
  the DOM selection the browser moves next is in the new text."
  [pending-caret]
  (reset! pending-caret (input/caret @flow/app-db))
  (react-dom/flushSync r/flush))

(defn- select-caret!
  "Puts the DOM selection where the last selection move left the caret
  (nothing is re-rendered by a move to place it)."
  [content pending-caret]
  (when-let [c (input/caret @flow/app-db)]
    (place-caret! content c))
  (reset! pending-caret nil))

(defonce ^{:private true
           :doc "Where typing left the caret, until the selection moves: [block-id offset]. The
  word being typed isn't underlined meanwhile (the spelling plugin leaves
  the mistake at the caret out until the selection moves)."}
  typed-at
  (atom nil))

(defn- on-before-input [vk object-id content-ref pending-caret ^js e]
  (let [rect-before (object-rect vk object-id)
        [anchor focus :as sel] (selection-now (.-current content-ref) pending-caret)
        input-type (.-inputType e)
        composing? (or (.-isComposing e) (#{"insertCompositionText" "deleteCompositionText"} input-type))
        delete! (fn [direction unit]
                  (flow/dispatch-sync ::input/delete vk object-id anchor focus direction unit)
                  (caret-after! pending-caret)
                  (remeasure! vk object-id rect-before))
        insert! (fn [text]
                  (flow/dispatch-sync :editor.core.state.hover/set-hover-block-id (first anchor))
                  (flow/dispatch-sync ::input/insert-replacement-text! vk object-id anchor focus text)
                  (reset! typed-at (let [c (input/caret @flow/app-db)] (when (vector? c) c)))
                  (caret-after! pending-caret)
                  (scroll-to-caret! vk (edited vk object-id))
                  (remeasure! vk object-id rect-before))]
    (when-not composing? (.preventDefault e))
    (reset! typed-at nil)
    (when (and sel (not composing?))
      (case input-type
        "insertText" (let [o (when (and (:page? vk) (not (:text-options vk)) (= "/" (.-data e)) (= anchor focus))
                               (edited vk object-id))
                           block (get-in o [:data :content (first anchor)])]
                       (if (and block (= :p (:tag block :p)) (empty? (layout/block-text block)))
                         ;; A slash in an empty paragraph of a doc opens the block menu, which takes the
                         ;; keyboard. Original: the insert-block (slash) plugin.
                         (do (flow/dispatch-sync :editor.block-menu.state/open-slash object-id (first anchor))
                             (reset! pending-caret nil)
                             ;; The menu is drawn and takes the keyboard now: what is typed right after
                             ;; the slash goes to its search line.
                             (react-dom/flushSync r/flush)
                             (some-> (js/document.querySelector "[data-wc=block-menu-search]") .focus))
                         (insert! (.-data e))))
        ;; Shift-enter: a soft return inside the block, where the text has them.
        "insertLineBreak" (if (editor/soft-returns? (get-in (edited vk object-id) [:data :object-type]))
                            (insert! "\n")
                            (let [new-id (random-uuid)]
                              (flow/dispatch-sync :editor.core.state.input/insert-new-line-at-focus vk object-id anchor focus new-id)
                              (caret-after! pending-caret)
                              (remeasure! vk object-id rect-before)))
        "insertFromPaste"
        (let [data (.-dataTransfer e)
              text (not-empty (some-> data (.getData "text/plain")))
              html (not-empty (some-> data (.getData "text/html")))
              files (some-> data .-files array-seq seq)]
          (when (or text html files)
            (flow/dispatch-sync :common.clipboard.state/handle-paste
                                {:id :editor :viewport-key vk :editor-id object-id :anchor anchor :focus focus}
                                {:text text :html html :files files
                                 :hiccup (not-empty (some-> data (.getData clipboard/hiccup-type)))})
            (caret-after! pending-caret)
            (remeasure! vk object-id rect-before)))
        "deleteContentBackward" (delete! :backward :char)
        "deleteContentForward" (delete! :forward :char)
        "deleteWordBackward" (delete! :backward :word)
        "deleteWordForward" (delete! :forward :word)
        ("deleteSoftLineBackward" "deleteHardLineBackward") (delete! :backward :line)
        ("deleteSoftLineForward" "deleteHardLineForward") (delete! :forward :line)
        ("deleteByCut" "deleteContent") (delete! :backward :char)
        "insertParagraph"
        (let [new-id (random-uuid)]
          (flow/dispatch-sync :editor.core.state.input/insert-new-line-at-focus vk object-id anchor focus new-id)
          (caret-after! pending-caret)
          (remeasure! vk object-id rect-before))
        nil))))

(defn- on-paste
  "A paste into the editor: what the clipboard holds goes to the editor's paste handler (through
  common.clipboard.state/handle-paste), as plain text when shift is down (mod-shift-V). Original:
  the editor's paste handler (WLd), on the paste event, with the clipboard's data (BLd)."
  [vk object-id content-ref pending-caret ^js e]
  (let [rect-before (object-rect vk object-id)
        [anchor focus :as sel] (selection-now (.-current content-ref) pending-caret)
        data (.-clipboardData e)
        text (not-empty (some-> data (.getData "text/plain")))
        html (not-empty (some-> data (.getData "text/html")))
        files (some-> data .-files array-seq seq)]
    ;; (A paste something else took, a table's, is left to it.)
    (when (and sel (or text html files) (not (.-defaultPrevented e)))
      (.preventDefault e)
      (flow/dispatch-sync :common.clipboard.state/handle-paste
                          {:id :editor :viewport-key vk :editor-id object-id :anchor anchor :focus focus
                           :plain-text? (flow/sub @flow/app-db :red.keyboard/key-down? :shift)}
                          {:text text :html html :files files
                           :hiccup (not-empty (some-> data (.getData clipboard/hiccup-type)))})
      (caret-after! pending-caret)
      (scroll-to-caret! vk (edited vk object-id))
      (remeasure! vk object-id rect-before))))

(defn- on-copy
  "Copy and cut of the selection keep its blocks (hiccup) along with the
  text, so pasting it back into an editor gives the same blocks. Original:
  the editor's copy handler (paste-hiccup's data)."
  [vk object-id content-ref pending-caret cut? ^js e]
  (let [[anchor focus :as sel] (selection-now (.-current content-ref) pending-caret)]
    (when (and sel (not= anchor focus))
      (let [o (input/object @flow/app-db vk object-id)
            [start end] (input/ordered o anchor focus)
            blocks (input/selection-blocks o start end)
            data (.-clipboardData e)
            native (js/window.getSelection)
            div (js/document.createElement "div")]
        (.preventDefault e)
        (when (pos? (.-rangeCount native))
          (.appendChild div (.cloneContents (.getRangeAt native 0))))
        (.setData data "text/plain" (clojure.string/join "\n" (map #(apply str (map :text (:leaves %))) blocks)))
        ;; The blocks go in the HTML too, which the system clipboard keeps (a type of our own it
        ;; may not): a span whose data-whi-clipboard holds them. Original: the editor's copy
        ;; (r0b: text/html with the span of the hiccup, C3b).
        (let [span (js/document.createElement "span")]
          (.setAttribute span "data-whi-clipboard" (pr-str blocks))
          (.setData data "text/html" (str (.-outerHTML span) (.-innerHTML div))))
        (.setData data clipboard/hiccup-type (pr-str blocks))
        (when cut?
          (let [rect-before (object-rect vk object-id)]
            (flow/dispatch-sync ::input/delete vk object-id anchor focus :backward :char)
            (caret-after! pending-caret)
            (remeasure! vk object-id rect-before)))))))

(defn- open-spelling-menu!
  "Opens the menu of the misspelled word in `span` of the editor `editor-id`."
  [vk editor-id ^js span]
  (when-let [block (.closest span "[data-block-id]")]
    (let [block-id (uuid (.getAttribute block "data-block-id"))
          start (js/parseInt (.getAttribute span "data-spell-start"))
          end (js/parseInt (.getAttribute span "data-spell-end"))
          o (input/object @flow/app-db vk editor-id)
          text (subs (layout/block-text (get-in o [:data :content block-id])) start end)
          r (.getBoundingClientRect span)]
      (spell-menu/cancel-close!)
      (spell-menu/show! {:vk vk :editor-id editor-id :block-id block-id :start start :end end :text text
                         :rect {:x (.-x r) :y (.-y r) :width (.-width r) :height (.-height r)}}))))

(defonce ^{:private true
           :doc "The x the caret is kept at while moving up and down through lines of different lengths."}
  goal-x (atom nil))

(defn- focus-rect
  "The client rect of the selection's focus (its block's, when the focus is
  in an empty one)."
  [^js content]
  (let [sel (js/window.getSelection)]
    (when (and sel (pos? (.-rangeCount sel)) (.-focusNode sel) (.contains content (.-focusNode sel)))
      (let [range (js/document.createRange)]
        (.setStart range (.-focusNode sel) (.-focusOffset sel))
        (.collapse range true)
        (let [rects (.getClientRects range)
              r (if (pos? (.-length rects)) (aget rects 0) (.getBoundingClientRect range))]
          (if (pos? (.-height r))
            r
            (some-> (let [n (.-focusNode sel)] (if (= 3 (.-nodeType n)) (.-parentElement n) n))
                    (.closest "[data-block-id]")
                    .getBoundingClientRect)))))))

(defn- focus-block-rect
  "The client rect of the block the selection's focus is in."
  [^js content]
  (let [sel (js/window.getSelection)
        n (some-> sel .-focusNode)]
    (when (and n (.contains content n))
      (some-> (if (= 3 (.-nodeType n)) (.-parentElement n) n) (.closest "[data-block-id]") .getBoundingClientRect))))

(defn- line-target
  "Where moving one visual line `direction` (:up :down), or to the start
  or end of the line (:line-start :line-end), takes the caret: the position
  at that point of the text, found from the rect of the caret. Nil when
  that is outside the text (the first and last lines move to its ends);
  :offscreen when the next line is out of the window."
  [^js content direction]
  (when-let [r (focus-rect content)]
    (let [b (.getBoundingClientRect content)
          x0 (or @goal-x (.-left r))
          mid (+ (.-top r) (/ (.-height r) 2))
          [x y] (case direction
                  :up [x0 (- (.-top r) 2)]
                  :down [x0 (+ (.-bottom r) 2)]
                  ;; (The edges of the focus's block, inside the text: those of the editor can be
                  ;; under something else, the sidebar's edge.)
                  :line-start [(+ (.-left (or (focus-block-rect content) b)) 1) mid]
                  :line-end [(- (.-right (or (focus-block-rect content) b)) 1) mid])]
      (when (and (#{:up :down} direction) (nil? @goal-x)) (reset! goal-x x0))
      (let [at (fn [y] (when-let [cr (some-> js/document .-caretRangeFromPoint (.call js/document x y))]
                         (when-let [pos (dom-position content (.-startContainer cr) (.-startOffset cr))]
                           [pos (.-startContainer cr) (.-startOffset cr)])))]
        (if (#{:up :down} direction)
          ;; The point just above or below the line can be in the space between two blocks:
          ;; the next line is the first one further on whose caret is on another line.
          (let [up? (= :up direction)
                step (if up? -4 4)
                ;; The middle of the line the caret at (node, offset) is on, when it isn't the caret's line.
                other-line (fn [^js node offset]
                             (let [range (js/document.createRange)]
                               (.setStart range node offset)
                               (.collapse range true)
                               (let [rects (.getClientRects range)
                                     pr (if (pos? (.-length rects)) (aget rects 0) (.getBoundingClientRect range))
                                     pr (if (pos? (.-height pr))
                                          pr
                                          (or (some-> (if (= 3 (.-nodeType node)) (.-parentElement node) node)
                                                      (.closest "[data-block-id]") .getBoundingClientRect)
                                              pr))
                                     pmid (+ (.-top pr) (/ (.-height pr) 2))]
                                 (when (if up? (< pmid (.-top r)) (> pmid (.-bottom r))) pmid))))]
            (loop [y y]
              (cond
                (not (if up? (>= y (.-top b)) (<= y (.-bottom b)))) nil
                ;; (Points out of the window have no caret position.)
                (not (if up? (>= y 0) (<= y js/window.innerHeight))) :offscreen
                :else (let [[pos node offset] (at y)
                            mid (when pos (other-line node offset))]
                        (if mid
                          ;; (A point above or below a line's text is at its start: the line is
                          ;; asked again at its middle.)
                          (or (first (at mid)) pos)
                          (recur (+ y step)))))))
          (first (at y)))))))

(defn- on-key-down [vk object content-ref pending-caret open-link! ^js e]
  (let [key (.-key e)
        mod? (or (.-metaKey e) (.-ctrlKey e))
        sel #(selection-now (.-current content-ref) pending-caret)]
    ;; Original: the editor's arrow key bindings (keyboard-move). Left and
    ;; right by character or word move the selection by the text, up, down,
    ;; home and end by the lines the text is laid out in (found from the
    ;; caret's rect); the page keys are the DOM selection's.
    ;; (Up and down pick in an open mention, emoji or slash menu: its plugin has them; so has left
    ;; in the emoji menu, which keeps it.)
    (when (and (#{"ArrowLeft" "ArrowRight" "ArrowUp" "ArrowDown" "Home" "End" "PageUp" "PageDown"} key)
               (not (and (#{"ArrowUp" "ArrowDown"} key)
                         (or (::search-state/open @flow/app-db) (:editor.slash.state/open @flow/app-db))))
               (not (and (= "ArrowLeft" key) (= :emoji (:mode (::search-state/open @flow/app-db))))))
      (when-not (#{"ArrowUp" "ArrowDown"} key) (reset! goal-x nil))
      (when-let [direction ({"ArrowLeft" :backward "ArrowRight" :forward "ArrowUp" :up "ArrowDown" :down
                             "Home" :line-start "End" :line-end} key)]
        (let [[anchor focus :as selection] (sel)
              o (input/object @flow/app-db vk (:item-id object))
              block-id (first focus)
              line? (#{:up :down :line-start :line-end} direction)
              unit (cond (.-metaKey e) :line-boundary (or (.-ctrlKey e) (.-altKey e)) :word
                         (#{:up :down} direction) :line (#{:line-start :line-end} direction) :line-boundary
                         :else :character)
              plain-line? (and line? selection (not (.-metaKey e)) (not (.-ctrlKey e)) (not (.-altKey e)))
              ;; Mod-Home and mod-End: the start and the end of the text.
              doc-edge? (and selection (#{:line-start :line-end} direction) (or (.-ctrlKey e) (.-metaKey e)) (not (.-altKey e)))
              target (if doc-edge?
                       (if (= :line-start direction) [(ffirst (input/sorted-blocks o)) 0] (input/end-position o))
                       (when plain-line?
                       (let [atomic? (and (#{:up :down} direction)
                                          (input/atomic-tags (get-in o [:data :content block-id :tag])))
                             t (when-not atomic? (line-target (.-current content-ref) direction))
                             ids (map first (input/sorted-blocks o))]
                         (cond
                           ;; On a block that is not text (an embed, a picture): the block before
                           ;; or after it.
                           atomic?
                           (let [[before after] (split-with #(not= % block-id) ids)]
                             (if (= :up direction)
                               (if-let [id (last before)] [id (count (nodes/text (input/block-content o id)))] [block-id 0])
                               (if-let [id (second after)] [id 0] [block-id 0])))
                           ;; The next line is out of the window: the block before or after.
                           (= :offscreen t)
                           (let [[before after] (split-with #(not= % block-id) ids)]
                             (if (= :up direction)
                               (if-let [id (last before)] [id (count (nodes/text (input/block-content o id)))] [(first ids) 0])
                               (if-let [id (second after)] [id 0] (input/end-position o))))
                           ;; Out of the block onto the next one with text: a block that is not
                           ;; text between (a divider, a picture) is where it stops, as the
                           ;; original's caret does on its own.
                           (and t (vector? t) (not= (first t) block-id))
                           (let [[before after] (split-with #(not= % block-id) ids)
                                 next-id (if (= :up direction) (last before) (second after))]
                             (if (and next-id (input/atomic-tags (get-in o [:data :content next-id :tag])))
                               [next-id 0]
                               t))
                           t t
                           ;; Past the first or last line: the ends of the text.
                           (= :up direction) [(first ids) 0]
                           (= :down direction) (input/end-position o)))))
              own? (and selection (or (and (or plain-line? doc-edge?) target) (move/own-move? o direction unit anchor focus)))]
          (if own?
            (do (.preventDefault e)
                (flow/dispatch-sync :editor.selection.move/keyboard-move vk (:item-id object) anchor focus direction unit
                                    (.-shiftKey e) target)
                (select-caret! (.-current content-ref) pending-caret))
            (do (reset! pending-caret nil)
                (flow/dispatch :editor.selection.move/keyboard-move vk (:item-id object) anchor focus direction unit
                               (.-shiftKey e) nil)))
          (scroll-to-caret! vk object)
          (flow/dispatch :editor.core.state.hover/set-hover-block-id block-id)
          (flow/dispatch :editor.core.state.hover/set-hover-block-id block-id)))
      (when-not (#{"ArrowLeft" "ArrowRight" "ArrowUp" "ArrowDown" "Home" "End"} key) (reset! pending-caret nil)))
    ;; The plugins' shortcuts (undo, select all, lists).
    (behavior/handle-key-down
     (:item-id object)
     {:vk vk :editor-id (:item-id object) :selection (sel)
      :caret-after! #(caret-after! pending-caret)
      :select-caret! #(select-caret! (.-current content-ref) pending-caret)
      :scroll! #(scroll-to-caret! vk object)}
     e)
    ;; In a doc: Esc leaves focus mode; the shortcuts of the text size
    ;; (mod -, mod =) and of a comment on the selection (mod shift M).
    (when (and (:page? vk) (= "Escape" key)
               (flow/sub @flow/app-db :page.zen-mode.state/zen-mode? (:item-id object)))
      (flow/dispatch :page.zen-mode.state/set-zen-mode (:item-id object) false))
    (when (and (:page? vk) mod? (#{"=" "+" "-"} key))
      (.preventDefault e)
      (flow/dispatch (let [down? (= "-" key)]
                       (case (:text-options vk)
                         :note (if down? :board.plan.note.editor.state.text-options/scale-down :board.plan.note.editor.state.text-options/scale-up)
                         :task (if down? :task.state.text-options.full-screen/scale-down :task.state.text-options.full-screen/scale-up)
                         (if down? :page.text-options.state/scale-down :page.text-options.state/scale-up)))))
    ;; Mod-K opens the command menu, from a doc's text too.
    (when (and (:page? vk) mod? (not (.-shiftKey e)) (not (.-altKey e)) (= "k" (.toLowerCase key)))
      (.preventDefault e)
      (flow/dispatch (keyword "command.state" "open-cmd-menu")))
    ;; Mod-F searches the doc. Original: the app's search bindings (Aue, aPd).
    (when (and (:page? vk) (= :page (object-type object)) mod? (not (.-shiftKey e)) (not (.-altKey e)) (= "f" (.toLowerCase key)))
      (.preventDefault e)
      (flow/dispatch :search.state.combined-menu/open-file-search (:item-id object)))
    (when (and (:page? vk) mod? (.-shiftKey e) (= "m" (.toLowerCase key)))
      (.preventDefault e)
      (when-let [[anchor focus] (sel)]
        (flow/dispatch :editor.blockument.comment.state/add-comment vk (:item-id object) anchor focus)))
    (if (= "Escape" key)
      nil ; (The keyboard plugin lets go of the hover and of the focus.)
      (do
        ;; The link menu. Original: the insert-link plugin's keybinding.
        (when (and mod? (.-shiftKey e) (= "u" (.toLowerCase key)))
          (.preventDefault e)
          (when-let [[anchor focus] (sel)]
            (open-link! anchor focus)))
        (when mod? (bar-freeze/unfreeze! (:file-id vk)))
        ;; Tab stays in the editor: it indents the selected blocks (shift-Tab
        ;; dedents them).
        ;; (A plugin that took the key, a table's move to the next cell or a
        ;; mind map node's new child, has prevented its default already.)
        (when (and (= "Tab" key) (not (.-defaultPrevented e)))
          (.preventDefault e)
          (when-let [[anchor focus] (sel)]
            (flow/dispatch-sync (if (.-shiftKey e)
                                  :editor.core.state.indent/dedent-selection
                                  :editor.core.state.indent/indent-selection)
                                vk (:item-id object) anchor focus)
            (caret-after! pending-caret)))
        ;; Keys belong to the editor, not the board's shortcuts.
        (.stopPropagation e)))))

(defn- editor-dom-id
  "Original: JD (the editor's id within its viewport)."
  [object vk]
  (str "board-" (:item-id object) "-" (:viewport-id vk)))

(def ^:private mark-tags
  "The element each mark is rendered as, with its class. Original: the mark
  plugins' element renderers (yD)."
  (into {} (for [[k tag] [[:b :b] [:i :i] [:s :s] [:code :code] [:highlight :mark] [:a :a] [:comment :span] [:ref :span]]]
             [k [tag (str (gensym (name k)))]])))

(def ^:private group-classes
  (into {} (for [k [:ul :ol :checklist :togglelist]] [k (str (gensym (str (name k) "-group")))])))
(def ^:private counter-class (str (gensym "counter")))
(def ^:private ind-class (str (gensym "ind")))
(def ^:private checkbox-inner-class (str (gensym "inner")))

(def ^:private spell-class (str (gensym "spell")))

(def ^:private squiggle-classes
  "The dotted underline of a misspelled word."
  "us-dda37dc9 us-45438bf3 us-3dda433a us-4ff1ac0d us-7f6930d6 us-f2a51213 us-c780cd37")

(defn- text-view
  "The text node `text` (at `pos` in its block) in node spans, those of the
  words `mistakes` finds in their spell spans, and those of a code block's
  syntax `tokens` in the color of their category. Original: the spelling
  plugin's mistake elements (spell) around the nodes, and the syntax
  highlighting of code blocks."
  [eid nidx text pos mistakes tokens]
  (let [text-end (+ pos (count text))
        hits (filter #(and (< (:start %) text-end) (> (:end %) pos)) mistakes)
        node (fn [s from]
               ;; `s` starts at `from` in the block: split by the tokens in it.
               (let [to (+ from (count s))
                     ts (filter #(and (< (:start %) to) (> (:end %) from)) tokens)]
                 (if (empty? ts)
                   [:span {:class (str "node-" eid) :data-nidx nidx} s]
                   (into [:<>]
                         (loop [out [] at from ts ts]
                           (if-let [{:keys [start end color]} (first ts)]
                             (let [a (max start from) b (min end to)]
                               (recur (cond-> out
                                        (< at a) (conj ^{:key at} [:span {:class (str "node-" eid) :data-nidx nidx} (subs s (- at from) (- a from))])
                                        true (conj ^{:key a} [:span {:class (str "node-" eid) :data-nidx nidx
                                                                     :style {:color (str "var(--" color ")")}}
                                                              (subs s (- a from) (- b from))]))
                                      b (rest ts)))
                             (cond-> out
                               (< at to) (conj ^{:key at} [:span {:class (str "node-" eid) :data-nidx nidx} (subs s (- at from))]))))))))]
    (if (empty? hits)
      (node text pos)
      (into [:<>]
            (loop [out [] at pos hits hits]
              (if-let [{:keys [start end]} (first hits)]
                (let [from (max start pos)
                      to (min end text-end)]
                  (recur (cond-> out
                           (< at from) (conj (with-meta (node (subs text (- at pos) (- from pos)) at) {:key at}))
                           true (conj ^{:key from} [:span {:class (str spell-class " " squiggle-classes)
                                                          :data-spell-start from :data-spell-end to}
                                                    (node (subs text (- from pos) (- to pos)) from)]))
                         to (rest hits)))
                (cond-> out
                  (< at text-end) (conj (with-meta (node (subs text (- at pos)) at) {:key at})))))))))

(defn- inline-nodes
  "The views of `nodes` and where in the block's text they end, from `pos`."
  [eid nidx nodes pos mistakes tokens]
  (reduce
   (fn [[out pos] [i node]]
     (cond
       (string? node) [(conj out (with-meta (text-view eid nidx node pos mistakes tokens) {:key i})) (+ pos (count node))]
       (= :soft-return (first node))
       [(conj out ^{:key i} [:span {:data-type "soft-return"} [:br]
                             [:span {:class (str "node-" eid) :data-nidx nidx :data-noffset 1} "\u2060"]])
        (inc pos)]
       (nodes/element? node)
       (let [[k attrs] (if (map? (second node)) [(first node) (second node)] [(first node) nil])
             [tag cls] (get mark-tags k [:span nil])
             [children pos'] (inline-nodes eid nidx (if attrs (drop 2 node) (rest node)) pos mistakes tokens)]
         [(conj out (with-meta (into [tag (cond-> {:class cls}
                                           (= :code k) (assoc :data-type "code")
                                           (:href attrs) (assoc :href (:href attrs))
                                           ;; Original: the link element's attributes (vl :a).
                                           (= :a k) (assoc :rel "noopener noreferrer" :tab-index -1 :draggable false :target "_blank")
                                           ;; The text a comment is on: its click opens the thread.
                                           ;; A mention: a chip of the name; an item's opens it.
                                           (= :ref k) (assoc :data-wc "mention"
                                                             :data-user-id (some-> (:user-id attrs) str)
                                                             :data-team-id (some-> (:team-id attrs) str)
                                                             :data-item-id (some-> (:item-id attrs) str)
                                                             :style (if (:user-id attrs)
                                                                      {:background "var(--color-person-chip-bg, oklch(72% 0.154803 301 / 15%))" :border-radius "4px"
                                                                       :color "var(--color-person-chip-text, oklch(55% 0.17 301))" :padding "0 2px"}
                                                                      {:background "var(--color-ref-bg, oklch(72% 0.154803 301 / 15%))" :border-radius "4px"
                                                                       :color "var(--color-ref-text, oklch(55% 0.17 301))" :padding "0 2px"})
                                                             :on-click (when (:item-id attrs)
                                                                         (fn [_]
                                                                           (flow/dispatch :editor.ref.preview.state/close)
                                                                           (flow/dispatch (keyword "app.boot" "open-item") (:item-id attrs))))
                                                             ;; A board's or doc's preview card. Original: preview-ref.
                                                             :on-mouse-enter (when (:item-id attrs)
                                                                               (fn [^js e]
                                                                                 (let [r (.getBoundingClientRect (.-currentTarget e))]
                                                                                   (flow/dispatch :editor.ref.preview.state/hover (:item-id attrs)
                                                                                                  {:x (.-left r) :y (.-top r) :width (.-width r) :height (.-height r)}))))
                                                             :on-mouse-leave (when (:item-id attrs) #(flow/dispatch :editor.ref.preview.state/leave)))
                                           (= :comment k) (assoc :data-comment-tag (str (:id attrs))
                                                                 :on-click (fn [_] (flow/dispatch :editor.blockument.comment.state/open-tag
                                                                                                  (:page attrs) (:id attrs)))))]
                                    children) {:key i}))
          pos'])
       :else [out pos]))
   [[] pos] (map-indexed vector nodes)))

(defn- inline-view
  "A block's inline content: text in node spans, marks as their elements,
  a soft return as a line break. Original: the node and element renderers
  (editor.core.views.element)."
  [eid nidx nodes mistakes tokens]
  (seq (first (inline-nodes eid nidx nodes 0 mistakes tokens))))

(defmulti placeholder-text
  "What an empty object's editor shows. Original: placeholder-text (POm)."
  (fn [object] (object-type object)))
(defmethod placeholder-text :default [_] "Add text")
(doseq [t [:mindmap :icon :code :w-annotation :page]] (defmethod placeholder-text t [_] nil))
(defmethod placeholder-text :note [_] "Add title")
(defmethod placeholder-text :comment [object] (get-in object [:data :placeholder]))
(defmethod placeholder-text :task [_] "Add title")
(defmethod placeholder-text :frame [object]
  ;; Original: the frame model's placeholder (JFm): a section is a frame marked :section (tF).
  (if (get-in object [:data :section]) "Section name" "Frame name"))

(defn- block-content
  "A block's content, or the placeholder when it is empty: the placeholder
  text shows in the first block of a one-block text. Original:
  block-placeholder-text (hUc) and the placeholder node (pig/kig)."
  [object eid i n block mistakes]
  (let [nidx (js/encodeURIComponent (str (:idx block)))]
    (if (empty? (layout/block-text block))
      ^{:key "placeholder"}
      [:span {:class (str placeholder-class " node-" eid " " ph-cursor-start-class " us-9cf0b126 us-a7164f45")
              :data-nidx nidx
              :style {"--placeholder-content" (pr-str (or (if (= :title (:tag block))
                                                            "untitled"
                                                            (when (and (zero? i) (<= n 1)) (placeholder-text object)))
                                                          ""))}}
       "\u2060"
       [:span {:class "us-6065b53b us-e2682575 us-a0802395"} "\u202f"]]
      (inline-view eid nidx (:content block) mistakes (:syntax-tokens block)))))

(defn- checkbox
  "A checklist item's box. Original: the fancy checkbox of the checklist
  plugin."
  [font-size checked? on-toggle]
  (let [{:keys [checkmark check-border check-radius spacing lh]} (layout/size-metrics font-size)
        color (if checked? "var(--us-fg-accent-gray-6baff86a)" "var(--us-fg-accent-blue-5536ed72)")]
    [:span {:class (str "us-697757cf us-2f32db7d us-0335ac08 fancy-checkbox-box " checkbox-inner-class " us-29a0b051")
            :content-editable false
            ;; The box takes the click, not the text: the caret stays where it is.
            :on-mouse-down (when on-toggle #(.preventDefault %))
            :on-click (when on-toggle (fn [^js e] (.stopPropagation e) (on-toggle)))
            :style {:border-radius (px check-radius) :height (px checkmark) :width (px checkmark)
                    :background-color "rgba(0, 0, 0, 0)" :top (px (/ (- lh checkmark) 2))
                    :margin-left (px (- (+ (/ spacing 2) (/ checkmark 2))))}}
     [:div {:role "checkbox" :tab-index -1 :aria-checked (boolean checked?)
            :class "us-29a0b051 us-2c0f3c06 us-a7b331c0 us-601513f5 us-f3397aed us-6f897a9f us-98400f23 us-ddaf8b98 us-48532285 us-841f5e76 us-5c948fe0 us-089367ae"
            :style {:border-width (px (if checked? 0 check-border)) :height (px checkmark) :width (px checkmark)}}]
     ;; The box's outline, its fill and the check. Original: the fancy checkbox's drawing.
     [:svg {:aria-hidden true :class "us-29a0b051 us-2c0f3c06 us-a7b331c0 us-e2682575"
            :height checkmark :width checkmark :view-box (str "0 0 " checkmark " " checkmark)}
      (let [inset (if checked? 0 (/ check-border 2))]
        [:rect {:x inset :y inset :width (- checkmark (* 2 inset)) :height (- checkmark (* 2 inset))
                :rx (- check-radius inset) :ry (- check-radius inset) :fill "none"
                :style {:stroke color :stroke-width (if checked? 0 check-border)}}])
      [:rect {:x 0 :y 0 :width checkmark :height checkmark :rx check-radius :ry check-radius
              :class (str "us-830c48f3" (when-not checked? " us-ef238612 us-384f5c61")) :style {:fill color}}]
      [:g {:class (str "us-830c48f3" (if checked? " us-c4a306ce" " us-ef238612 us-384f5c61"))}
       [:svg {:height checkmark :width checkmark :view-box "0 0 18 18"}
        [:path {:fill "var(--us-fg-on-color-31249f46)" :d "M7.05246 12.703L4.71542 10.6327C4.32275 10.2848 4.26832 9.69092 4.59149 9.27785C4.94407 8.82589 5.60426 8.76563 6.03313 9.14566L7.64267 10.5715L11.8624 5.36868C12.2043 4.94686 12.8205 4.87688 13.2479 5.21123C13.6867 5.55432 13.7589 6.18998 13.4082 6.62249L8.53443 12.632C8.19279 13.0529 7.57658 13.1229 7.14892 12.7895C7.11442 12.7623 7.08235 12.7331 7.05246 12.703Z"}]]]]]))

(defn- page-fs
  "`k` times the doc's font size (the text size setting, --page-fs)."
  [k] (str "calc(var(--page-fs) * " k ")"))

(defn- page-lh
  "`k` times the doc's line height (--page-lh)."
  [k] (str "calc(var(--page-lh) * " k ")"))

(defn- page-vars
  "The CSS variables of a doc's text size and layout (page.text-options.state),
  which its blocks' sizes follow. The sizes below were measured from the
  original's page at the medium size (18px text, 26px lines) and are kept in
  proportion to it for the others."
  [{:keys [font-size line-height ideal-text-width]}]
  {"--page-fs" (px font-size) "--page-lh" (px line-height) "--ideal-text-width" (px ideal-text-width)})

(defn- text-metrics-sub
  "The subscription of the text size and width of the doc, note or task editor
  `vk` is of (a note's description has its own: :text-options :note, a task
  page's :text-options :task)."
  [vk]
  (case (:text-options vk)
    :note :board.plan.note.editor.state.text-options/metrics
    :task :task.state.text-options.full-screen/metrics
    :page.text-options.state/metrics))

(def ^:private title-class (str (gensym "title")))
(def ^:private divider-class (str (gensym "divider")))
(def ^:private child-block-class (str (gensym "child-block")))
(def ^:private code-group-class (str (gensym "code-block-group")))
(def ^:private code-inner-class (str (gensym "cbg")))

(def ^:private heading-elements
  "The element of each of the doc's headings (a :h1 block is an h2: the title is the h1)."
  {:h1 :h2 :h2 :h3 :h3 :h4})

(defn- page-layout-rules
  "The layout of a doc's blocks in its text theme, for the content class
  `content-cls`: the margins between blocks of each type, the title and
  headings, the bullets and numbers of lists, the code block's box, and
  the drawn caret, which shows while the editor has the focus. In units of
  the doc's text size (--page-fs) and line height (--page-lh). Original:
  the :pages and :default block styles of the editor theme (yD, main.js
  514835 and 441225), and the theme's base rules."
  [content-cls]
  (let [c (str "." content-cls)
        b (str "." block-class)
        p (str "." p-class)
        m #(str "." (metrics-classes %))
        g #(str "." (group-classes %))
        lists [:ul :ol :checklist]
        rule (fn [sel & kvs] (str sel "{" (apply str (map (fn [[k v]] (str (name k) ":" v ";")) (partition 2 kvs))) "}"))
        each (fn [suffix is] (apply str (interpose "," (for [i is] (str c " " (m :ul) " ." counter-class "." ind-class "-" i suffix)))))]
    (str
     (rule (str c " " b) :margin "0 auto" :max-width "var(--ideal-text-width)" :position "relative")
     (rule (str c " > " b ":first-child") :margin-top "0 !important")
     (rule (str c " > " b ":last-child") :margin-bottom "0")
     (rule (str c " ." child-block-class " > " b ":first-child") :margin-top "0 !important")
     (rule (str c " ." child-block-class " > " b ":last-child") :margin-bottom "0")
     (rule (str "." interactive-class " ." display-cursor-class) :display "none")
     (rule (str "." interactive-class ":focus-within ." display-cursor-class) :display "block")
     ;; (And while the block menu's search line has it: the caret stays in the block the menu is for.)
     (rule (str "[data-wc=editor-page]:has([data-wc=block-menu-search]:focus) ." display-cursor-class) :display "block")
     (rule (str c " ." title-class) :font-size (page-fs 2.2) :font-weight "700" :line-height (page-lh 1.6)
           :margin-bottom (page-lh 0.8))
     (rule (str c " " p) :margin-top (page-lh 0.66))
     (rule (str c " " (m :h1) " + " p) :margin-top (page-lh 0.33))
     (rule (str c " " (m :h2) " + " p) :margin-top (page-lh 0.2))
     (rule (str c " " (m :h3) " + " p) :margin-top "2px")
     (apply str (for [k (conj lists :togglelist)] (rule (str c " " (g k) " > " p) :margin-top "6px")))
     (rule (str c " " (m :h1)) :font-size (page-fs 1.7) :font-weight "700" :line-height (page-lh 1.3)
           :margin-top (page-lh 1.3) :margin-bottom "4px")
     (rule (str c " " (m :h2)) :font-size (page-fs 1.35) :font-weight "700" :line-height (page-lh 1.13)
           :margin-top (page-lh 1))
     (rule (str c " " (m :h1) " + " (m :h2)) :margin-top (page-lh 0.66))
     (rule (str c " " (m :h3)) :font-size (page-fs 1.1) :font-weight "700" :line-height (page-lh 1)
           :margin-top (page-lh 0.8) :margin-bottom "0")
     (rule (str c " ." divider-class) :margin-top (page-lh 1) :margin-bottom (page-lh 1))
     (rule (str c " " (m :quote-block)) :margin-top (page-lh 0.66) :margin-bottom (page-lh 0.4))
     ;; Code blocks: a line per block, in a box.
     (rule (str c " ." code-group-class) :margin-top (page-lh 0.66) :margin-bottom (page-lh 0.66))
     (rule (str c " ." code-inner-class) :background-color "transparent"
           :box-shadow "inset 0 0 0 1px var(--color-code-border)" :text-align "left" :border-radius "4px"
           :padding "8px 8px 8px 0" :position "relative" :word-break "break-all")
     (rule (str c " ." code-inner-class "::before") :background-color "var(--color-code-block-bg)"
           :border-radius "3.5px" :content "\"\"" :inset "0.5px" :pointer-events "none" :position "absolute")
     (rule (str c " " (m :code-block)) :padding-left "8px" :font-family "Monsical, Courier, monospace"
           :font-size (page-fs 0.85) :line-height (page-lh 1) :display "block" :position "relative" :width "auto")
     ;; Lists: the items, their bullets and numbers.
     (apply str (for [k (conj lists :togglelist)]
                  (str (rule (str c " " (m k)) :margin-top "6px" :margin-bottom "0")
                       (rule (str c " " (g k)) :margin-top "4px" :margin-bottom "0"))))
     (rule (str c " " (m :ul)) :list-style-position "outside")
     (rule (str c " " (m :ul) "::marker") :color "transparent" :pointer-events "none")
     (rule (str c " " (m :ul) " ." counter-class) :user-select "none")
     (rule (str c " " (m :ul) " ." counter-class "::before") :width "6px" :height "6px"
           :top "calc((var(--page-lh) - 6px) / 2)" :border "1px solid" :position "absolute" :content "\"\""
           :margin-left "-16px" :border-radius "50%" :box-sizing "border-box" :pointer-events "none"
           :background "currentcolor")
     (rule (each "::before" [1 4 7]) :background "transparent" :border-radius "50%")
     (rule (each "::before" [2 5 8]) :background "currentcolor" :border-radius "0")
     (rule (str c " " (m :ol)) :list-style-position "outside" :counter-increment "var(--counter)")
     (rule (str c " " (m :ol) "::marker") :color "transparent" :content "counter(var(--counter))")
     (rule (str c " " (m :ol) " ." counter-class) :user-select "none")
     (rule (str c " " (m :ol) " ." counter-class "::before") :content "counter(var(--counter)) '.'"
           :margin-left "-58px" :pointer-events "none" :position "absolute" :text-align "right" :width "50px"
           :white-space "nowrap")
     (rule (str c " " (m :checklist)) :list-style "none")
     (rule (str c " " (m :checklist) " ." checkbox-inner-class) :width "16px" :height "16px" :position "absolute")
     (rule (str c " " (m :togglelist)) :list-style "none")
     ;; The marks. Original: the :default styles of the marks (yD [:default :code] …).
     (rule (str c " ." (second (mark-tags :code))) :background-color "var(--color-inline-code-bg,var(--color-code-bg))"
           :background-clip "padding-box" :border "1px solid var(--color-code-border)" :border-radius "2px"
           :font-family "Monsical, Courier, monospace" :font-size "0.85em" :padding "2px 5px" :margin-right "1px")
     (rule (str c " ." (second (mark-tags :highlight))) :color "inherit" :background-color "var(--color-highlight-bg)"
           :mix-blend-mode "var(--highlight-blend-mode)")
     ;; Inside a callout the blocks sit closer.
     (let [in (str c " " (m :callout) " ." child-block-class " ")]
       (str (rule (apply str (interpose "," (concat [(str in p) (str in "." divider-class)]
                                                    (for [k (conj lists :togglelist)] (str in (m k)))
                                                    (for [k (conj lists :togglelist)] (str in (g k))))))
                  :margin-block "0")
            (rule (str in (m :quote-block)) :margin-block "7px")
            (rule (str c " " (m :callout) " ." code-group-class) :margin-block "7px"))))))

(defn- board-text-rules
  "The rules of a board object's text in its editor (content class `content-cls`, text of
  `font-size`): list items' bullets and numbers, placed for the text size, and the marks drawn
  as the doc's. Original: the :default block and mark styles (yD [:default :ul] …, Y1b) over the
  :board-text/<size> theme's :indent-spacing, :bullet-size and :base-line-height."
  [content-cls font-size]
  (let [{:keys [lh spacing bullet]} (layout/size-metrics font-size)
        c (str "." content-cls)
        m #(str "." (metrics-classes %))
        g #(str "." (group-classes %))
        rule (fn [sel & kvs] (str sel "{" (apply str (map (fn [[k v]] (str (name k) ":" v ";")) (partition 2 kvs))) "}"))
        each (fn [is] (apply str (interpose "," (for [i is] (str c " " (m :ul) " ." counter-class "." ind-class "-" i "::before")))))]
    (str
     (rule (str c " > ." block-class ":first-child") :margin-top "0 !important")
     (rule (str c " ." block-class) :margin "0 auto" :max-width "var(--ideal-text-width)" :position "relative")
     (apply str (for [k [:ul :ol :checklist]]
                  (str (rule (str c " " (m k)) :margin-top "0" :margin-bottom "0")
                       (rule (str c " " (g k)) :margin-top "0" :margin-bottom "0"))))
     (rule (str c " " (m :ul)) :list-style-position "outside")
     (rule (str c " " (m :ul) "::marker") :color "transparent" :pointer-events "none")
     (rule (str c " " (m :ul) " ." counter-class) :user-select "none")
     (rule (str c " " (m :ul) " ." counter-class "::before") :width (px bullet) :height (px bullet)
           :top (px (js/Math.floor (* 0.5 (- lh bullet)))) :border "1px solid" :position "absolute" :content "\"\""
           :margin-left (px (js/Math.floor (* -0.5 (+ spacing bullet)))) :border-radius "50%" :box-sizing "border-box"
           :pointer-events "none" :background "currentcolor")
     (rule (each [1 4 7]) :background "transparent" :border-radius "50%")
     (rule (each [2 5 8]) :background "currentcolor" :border-radius "0")
     (rule (str c " " (m :ol)) :list-style-position "outside" :counter-increment "var(--counter)")
     (rule (str c " " (m :ol) "::marker") :color "transparent" :content "counter(var(--counter))")
     (rule (str c " " (m :ol) " ." counter-class) :user-select "none")
     (rule (str c " " (m :ol) " ." counter-class "::before") :content "counter(var(--counter)) '.'"
           :margin-left "-58px" :pointer-events "none" :position "absolute" :text-align "right" :width "50px"
           :white-space "nowrap")
     (rule (str c " " (m :checklist)) :list-style "none")
     (rule (str c " ." (second (mark-tags :code))) :background-color "var(--color-inline-code-bg,var(--color-code-bg))"
           :background-clip "padding-box" :border "1px solid var(--color-code-border)" :border-radius "2px"
           :font-family "Monsical, Courier, monospace" :font-size "0.85em" :padding "2px 5px" :margin-right "1px")
     (rule (str c " ." (second (mark-tags :highlight))) :color "inherit" :background-color "var(--color-highlight-bg)"
           :mix-blend-mode "var(--highlight-blend-mode)"))))

(def ^:private placeholder-rules
  "An empty block's placeholder: its text after the caret, faded, on one line
  cut with an ellipsis. Original: the content class's placeholder rules (nig)."
  (str "." content-class " ." placeholder-class "." ph-cursor-start-class "::after"
       "{content:var(--placeholder-content);color:var(--color-placeholder);min-width:100%"
       ";white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"))

(defn- selection-rules
  "The selection wash of an editor with the theme class `theme-cls`: the
  theme's blur color, its focus color while the editor has the focus.
  Original: the theme's :focus-within rule and the content's
  --native-selection-background."
  [theme-cls content-cls]
  (str "." theme-cls ":focus-within{--selection-color:var(--color-selection-focus)"
       ";--callout-selection-color:var(--color-selection-focus-callout,var(--color-selection-focus))}"
       "." content-cls "{--native-selection-background:var(--selection-color)}"
       "." content-cls "::selection{background-color:transparent}"
       "." content-cls " ::selection{background:var(--native-selection-background)}"))

(defn- page-rules
  "The rules of a doc's text theme (pages) for the theme class `theme-cls`
  and content class `content-cls`: its colors, the selection wash, the
  placeholder and the colors of the editor's own context bar."
  [theme-cls content-cls]
  (str "." content-cls "{color:var(--color-text)"
       ";white-space:pre-wrap;overflow-wrap:break-word}"
       (selection-rules theme-cls content-cls)
       "." content-cls " a{color:var(--color-link);text-decoration:none}"
       placeholder-rules
       "[data-wc=start-hint]::before{content:\"Start writing, or type \"}"
       "[data-wc=start-hint]::after{content:\" for commands\"}"
       "[data-wc=start-hint-key]::before{content:\"/\"}"
       ;; The colors of the editor's own context bar.
       ".contextbar-theme-pages{--button:oklch(61% 0.148288 249);--button-hover:oklch(65% 0.136676 249)"
       ";--background:oklch(33% 0.029558 248);--background-dark:#19242E;--selected:oklch(61% 0.148288 249)"
       ";--menu-separator:oklch(47% 0.032202 248 / 30%);--selected-hover:oklch(57% 0.147807 249)"
       ";--input-background:oklch(20% 0.0201 248);--menu-item-hover:oklch(47% 0.032202 248);--hover:oklch(20% 0.0201 248)"
       ";--subopts:oklch(76% 0.091986 249);--button-focus-ring:oklch(69% 0.119271 249)}"))

(defn- block-view
  "One block: a paragraph, or a list item with its counter or checkbox."
  [object eid font-size underlined i n [id block]]
  (let [tag (:tag block :p)
        page? (= :page (object-type object))
        pointer? (and page? (= id (<sub :editor.core.state.hover/pointer-block-id)))
        ;; An empty doc's first paragraph, with the caret in it, says how to start, beside
        ;; its Add block button. Original: the block hint (tYf with nYf).
        start? (and page? (= :p tag) (= 1 i) (empty? (layout/block-text block))
                    (<sub :editor.core.state.focus/dom-focus? (:item-id object))
                    (let [{:keys [object-id anchor focus]} (<sub :editor.core.views.input/selection)]
                      (and (= object-id (:item-id object)) (= anchor focus) (= id (first anchor))))
                    (every? (fn [[_ b]] (and (#{:p :title} (:tag b :p)) (or (= :title (:tag b)) (empty? (layout/block-text b)))))
                            (get-in object [:data :content])))
        handle (cond
                 start? [:<>
                         [block-button/handle (:item-id object) id tag pointer? false :empty? true]
                         [:span {:content-editable false :data-wc "start-hint"
                                 :style {:position :absolute :left 0 :top 0 :white-space :nowrap :pointer-events :none
                                         :user-select :none :color "var(--color-placeholder)"}}
                          ;; (Its words are the rules' content, not text of the block, which the
                          ;; caret and the text are read from.)
                          [:span {:data-wc "start-hint-key"
                                  :style {:display :inline-block :margin "0 6px" :padding "0 5px" :border-radius "4px"
                                          :font-size "16px" :line-height "22px" :background "var(--us-bg-accent-gray-95ac46c9)"}}]]]
                 (and page? (or pointer? (= id (<sub :editor.core.state.hover/hover-block-id))))
                 [block-button/handle (:item-id object) id tag pointer? (pos? (:callout-level block 0))
                  :empty? (and (= :p tag) (empty? (layout/block-text block)))])
        mistakes (get underlined id)
        block (cond-> block (get-in underlined [::tokens id]) (assoc :syntax-tokens (get-in underlined [::tokens id])))
        level (:indent block 0)
        spacing (if page? 26 (:spacing (layout/size-metrics font-size)))
        list? (#{:ul :ol :checklist} tag)
        units (+ level (if list? 1 0))
        ;; In a doc a list's indent is the width its bullets are drawn for; the
        ;; indent of other blocks follows the line height.
        pad (if (and page? (not list?)) (page-lh units) (px (* spacing units)))
        ;; What the object type's plugins add to the block's style (a wireframe
        ;; component's text looks as drawn).
        css (plugin-views/block-css-of (:item-id object) object id block)
        ;; In a doc, the class of the block's type places it (page-layout-rules).
        type-class (cond list? (metrics-classes tag)
                         (#{:h1 :h2 :h3} tag) (when page? (metrics-classes tag))
                         (#{:image :attachment :table :embed :nest :divider :togglelist :code-block} tag) (when-not page? p-class)
                         :else p-class)
        attrs {:class (cx block-class type-class) :data-block-id (str id)
               :id (str "block-" eid "-" id)
               :style (if (= :ol tag)
                        {"--counter" (str "editor-indent" level) :padding-left pad}
                        {:padding-left pad})}]
    (case tag
      :title ^{:key (str id)} [:h1 (assoc attrs :class (str block-class " " title-class) :style (merge {:padding-left 0} css))
                               (block-content object eid i n block mistakes)]
      (:h1 :h2 :h3)
      (let [f (layout/heading-factors tag)
            lhb (layout/line-height font-size)]
        ^{:key (str id)} [(heading-elements tag)
                          (assoc attrs :style (if page?
                                                {:padding-left 0}
                                                {:font-size (px (* f font-size)) :font-weight 700 :line-height (px (* f lhb))
                                                 :margin 0 :padding-left 0}))
                          handle (block-content object eid i n block mistakes)])
      (:image :attachment) ^{:key (str id)} [image-views/block attrs (:item-id object) id block]
      :table ^{:key (str id)} [@table-block-view attrs block]
      :embed ^{:key (str id)} [embed-views/block attrs (:item-id object) id block]
      :nest ^{:key (str id)} [nest-views/nest-block (-> attrs (update :class str " nest default-nest") (dissoc :style)) block]
      :divider ^{:key (str id)}
      [:div (assoc attrs :class (cx block-class divider-class)
                         :style {:height "16px" :padding-left 0
                                 :color (if (= :line (:deco block)) "var(--color-divider, oklch(0.75 0.015 248))" "var(--color-divider-diamonds, oklch(0.75 0.015 248))")})
       (if (= :line (:deco block))
         [:svg {:width "100%" :height 16 :role "separator"} [:rect {:y "50%" :height 1 :width "100%" :fill "currentColor"}]]
         [:svg {:width 28 :height 16 :role "separator" :style {:display :block :margin "0 auto"}}
          [:path {:transform "translate(0, 5)" :fill "currentColor"
                  :d "M22.15 3.364a.515.515 0 010-.728L24.637.151a.515.515 0 01.728 0l2.485 2.485a.515.515 0 010 .728l-2.485 2.485a.515.515 0 01-.728 0l-2.485-2.485zM11.15 3.364a.515.515 0 010-.728L13.637.151a.515.515 0 01.728 0l2.485 2.485a.515.515 0 010 .728l-2.485 2.485a.515.515 0 01-.728 0l-2.485-2.485zM.15 3.364a.515.515 0 010-.728L2.637.151a.515.515 0 01.728 0l2.485 2.485a.515.515 0 010 .728L3.364 5.849a.515.515 0 01-.728 0L.151 3.364z"}]])]
      :togglelist ^{:key (str id)}
      [:li (update attrs :style merge {:position :relative :max-width "var(--ideal-text-width)" :margin (str (page-lh 0.66) " auto 0")
                                       :padding-left (str "calc(" pad " + var(--page-lh))")})
       [:div {:content-editable false :style {:position :absolute :left (str "calc(" pad " + 3px)") :top 0 :width "20px" :height (page-lh 1)
                                              :display :flex :align-items :center :justify-content :center}}
        [:button {:type "button" :aria-expanded (not (:collapsed? block)) :aria-description (if (:collapsed? block) "Expand" "Collapse")
                  :on-mouse-down #(.preventDefault %)
                  :on-click (fn [^js e]
                              (flow/dispatch :editor.core.state.hover/set-hover-block-id id)
                              (flow/dispatch :editor.core.state.hover/set-hover-closest-block-id id)
                              ;; With alt the toggles beside it follow, with shift the ones inside it.
                              (flow/dispatch (cond (and (.-altKey e) (.-shiftKey e)) :editor.toggle.state/toggle-peers-recursively
                                                   (.-altKey e) :editor.toggle.state/toggle-peers
                                                   (.-shiftKey e) :editor.toggle.state/toggle-recursively
                                                   :else :editor.toggle.state/toggle-block-id)
                                             (:item-id object) id))
                  :style {:width "16px" :height "16px" :border 0 :background :none :cursor :pointer :padding 0
                          :color "var(--color-link, rgb(26,125,204))" :display :flex :align-items :center :justify-content :center}}
         [:svg {:width 5 :height 9 :fill "currentColor"
                :style {:transform (if (:collapsed? block) "none" "rotate(90deg)")}}
          [:path {:d "M4.7962 4.9004C5.0679 4.6892 5.0679 4.3108 4.7962 4.0996L0.97649 1.13032C0.59428 0.83321 0 1.07691 0 1.53075V7.4693C0 7.9231 0.59428 8.1668 0.97649 7.8697L4.7962 4.9004Z"}]]]]
       handle (block-content object eid i n block mistakes)]
      :code-block ^{:key (str id)}
      [:code
       (if page?
         (assoc attrs :class (cx block-class (metrics-classes :code-block)) :style {:min-height (page-lh 1)})
         (assoc attrs :style (cond-> {:display :block :font-family layout/code-font-family :white-space "pre-wrap" :padding "0 8px"
                                      :font-size (px (* 0.85 font-size)) :line-height (px (layout/line-height font-size))}
                               (:gutter block) (assoc :position :relative :padding-left (px (:pad (:gutter block)))))))
       handle
       (when-let [g (:gutter block)]
         [:span {:aria-hidden true :style {:position :absolute :left 0 :top 0 :width (px (:width g)) :text-align :center
                                           :user-select :none :pointer-events :none :color "var(--color-code-line-number)"}}
          (:line-n block)])
       (block-content object eid i n block mistakes)]
      (:ul :ol) ^{:key (str id)} [:li (assoc attrs :aria-level (inc level))
                                  [:span {:aria-hidden true :class (str counter-class " " ind-class "-" level)}]
                                  (block-content object eid i n block mistakes)]
      :checklist ^{:key (str id)}
      [:li attrs
       ;; A checked item's text is struck through and dimmed. Original: the checklist block's renderer.
       [:span (if (:checked? block)
                {:class "us-697757cf us-4bff2973 us-ff512355"
                 :style {:color "var(--us-fg-subtlest-275828fc)" :text-decoration-thickness "1px"
                         "--color-link" "var(--us-fg-accent-blue-5536ed72)"}}
                {:class "us-697757cf us-4bff2973"})
        [checkbox font-size (:checked? block)
         (when page? #(flow/dispatch :editor.core.views.input/toggle-checked (:item-id object) [id]))]
        (block-content object eid i n block mistakes)]]
      ^{:key (str id)} [:p (cond
                             (and page? (or (pos? (:callout-level block 0)) (pos? (:quote-level block 0))))
                             (update attrs :style merge {:padding-left (px (* 16 (:quote-level block 0)))})
                             page? attrs
                             :else (if-let [{:keys [left top width height]} (block-box object block)]
                                     (update attrs :style merge css {:position :absolute :left (px left) :top (px top)
                                                                 :width (px width) :height (px height) :white-space :pre
                                                                 :padding 0})
                                     (update attrs :style merge css)))
                        handle
                        (block-content object eid i n block mistakes)])))

(defn- list-group
  "Consecutive list items of one kind, deeper levels in lists of their own.
  Original: the list group renderer (ul-group / ol-group)."
  [tag level items render]
  (into [(if (= :ol tag) :ol :ul)
         (cond-> {:class (str block-class " " (group-classes tag) " us-b22999e9")}
           (= :ol tag) (assoc :style {:counter-reset (str "editor-indent" level " 0")}))]
        (loop [out [] items items]
          (if-let [[_ b :as it] (first items)]
            (if (> (:indent b 0) level)
              (let [[deeper more] (split-with #(> (:indent (second %) 0) level) items)]
                (recur (conj out (with-meta (list-group tag (inc level) deeper render) {:key (str "g" (first (first deeper)))})) more))
              (recur (conj out (render it)) (rest items)))
            out))))

(declare flat-blocks-view)

(defn- blocks-view
  "The blocks: paragraphs, and lists grouped as the editor nests them; in a
  doc, callouts and quotes (blocks with a :callout-level or :quote-level) in
  a box and a bar of their own."
  [object eid font-size underlined]
  (let [bs (vec (sort-by (comp str :idx val) (get-in object [:data :content])))
        ;; The syntax tokens of the code blocks, with the mistakes of the blocks.
        underlined (cond-> underlined
                     (some (fn [[_ b]] (= :code-block (:tag b))) bs) (assoc ::tokens (render/code-line-tokens bs)))
        ;; The @ that opened the search menu shows in its color meanwhile.
        underlined (if-let [{:keys [editor-id block-id start trigger mode] :as open} (<sub ::search-state/open)]
                     (if (= editor-id (:item-id object))
                       (update-in underlined [::tokens block-id]
                                  (fn [ts] (vec (sort-by :start (conj (vec ts) {:start start :end (+ start (count trigger) (if (= :emoji mode) (count (search-state/query @flow/app-db open)) 0))
                                                                                 :color "color-search-trigger"})))))
                       underlined)
                     underlined)
        page? (= :page (object-type object))
        ;; The toggles a search opened show open (the doc keeps them collapsed).
        opened (when page? (<sub :page.search.state/expanded))
        bs (cond->> bs (seq opened) (mapv (fn [[id b :as it]] (if (contains? opened id) [id (assoc b :collapsed? false)] it))))
        ;; The blocks under a collapsed toggle (deeper than it) are hidden.
        bs (if page?
             (second (reduce (fn [[hide-below out] [_ b :as it]]
                               (let [level (:indent b 0)]
                                 (cond
                                   (and hide-below (> level hide-below)) [hide-below out]
                                   (and (= :togglelist (:tag b)) (:collapsed? b)) [level (conj out it)]
                                   :else [nil (conj out it)])))
                             [nil []] bs))
             bs)]
    (if-not page?
      (doall (flat-blocks-view object eid font-size underlined bs (count bs) (into {} (map-indexed (fn [i [id _]] [id i]) bs))))
      (let [n (count bs)
            index (into {} (map-indexed (fn [i [id _]] [id i]) bs))]
        (doall
         (mapcat
         (fn [callout-run]
           (let [callout? (pos? (:callout-level (second (first callout-run)) 0))
                 ;; A quote's blocks in its box, those quoted deeper in a box of their own inside it.
                 quoted (fn quoted [run level]
                          (doall (mapcat
                                  (fn [quote-run]
                                    (if (> (:quote-level (second (first quote-run)) 0) level)
                                      [^{:key (str "q" level (ffirst quote-run))}
                                       ;; (Its bar, at the indent of its level, in the color of the level.)
                                       [:blockquote {:class (str block-class " " (:quote-block metrics-classes))
                                                     :style {:background-image (str "linear-gradient(90deg, var("
                                                                                    (["--us-bg-quote-1-b3d50fa2" "--us-bg-quote-2-9442c3e6" "--us-bg-quote-3-a2295eaa"] (mod level 3))
                                                                                    ") 100%, transparent 100%)")
                                                             :background-position (str (* 16 level) "px center")
                                                             :background-repeat "no-repeat" :background-size "3px 100%"
                                                             :color "var(--us-fg-subtle-ec02c4a4)"}}
                                        [:div {:class child-block-class} (quoted quote-run (inc level))]]]
                                      (doall (flat-blocks-view object eid font-size underlined quote-run n index))))
                                  (partition-by (fn [[_ b]] (> (:quote-level b 0) level)) run))))
                 inner (quoted callout-run 0)]
             (if callout?
               (let [[first-id first-block] (first callout-run)]
                 [^{:key (str "c" first-id)}
                  [:div {:role "note" :class (str block-class " " (:callout metrics-classes)) :data-callout-id (str first-id)
                         :style {:position :relative :margin "13px auto" :max-width "var(--ideal-text-width)"
                                 :padding "7px 12px 7px 40px" :border-radius "3px"
                                 :background (callout-state/background (:callout-color first-block callout-state/default-color))}}
                   [callout-views/button (:item-id object) first-id (:callout-color first-block callout-state/default-color)
                    (:callout-icon first-block callout-state/default-icon)]
                   [:div {:class child-block-class} inner]]])
               inner)))
         (partition-by (fn [[_ b]] (pos? (:callout-level b 0))) bs)))))))

(defn- flat-blocks-view
  [object eid font-size underlined bs n index]
  (let [render (fn [[id _ :as it]] (block-view object eid font-size underlined (index id) n it))
        code-object? (= :code (object-type object))
        numbered? (fn [run] (or (get-in object [:data :line-numbers?]) (:line-numbers? (second (first run)))))]
    (mapcat (fn [run]
              (let [tag (:tag (second (first run)))
                    gutter (when (and (= :code-block tag) (numbered? run))
                             (render/code-gutter (* 0.85 font-size) (count run)))]
                (cond
                  (#{:ul :ol :checklist} tag)
                  [(with-meta (list-group tag 0 run render) {:key (str "g" (first (first run)))})]
                  (= :code-block tag)
                  (let [lines [(when gutter
                                 [:div {:aria-hidden true :style {:position :absolute :top 0 :bottom 0 :left (:width gutter)
                                                                  :border-left "1px solid var(--color-code-line-divider)" :pointer-events :none}}])
                               (doall (map-indexed (fn [i [id b]] (render [id (cond-> b gutter (assoc :gutter gutter :line-n (inc i)))])) run))]]
                    (if (= :page (object-type object))
                      ;; In a doc, the code block's box is the theme's (page-layout-rules).
                      ;; Original: the code block group renderer (code-block-group > cbg).
                      [^{:key (str "g" (first (first run)))}
                       [:div {:class (str block-class " " code-group-class)}
                        (into [:div {:class code-inner-class}] lines)]]
                      [(with-meta
                        (into [:div {:class (str block-class " " (:code-block metrics-classes))
                                    :style {:position :relative :padding "8px 0" :background "var(--color-code-block-bg)" :border-radius "4px"
                                            :border "1px solid var(--color-code-border)" :box-sizing "border-box"
                                            :width (if code-object? "100%" "fit-content")}}]
                              lines)
                        {:key (str "g" (first (first run)))})]))
                  :else (map render run))))
            (partition-by (fn [[_ b]] (if (#{:ul :ol :checklist :code-block} (:tag b)) (:tag b) (gensym))) bs))))

(def ^:private theme-classes (atom {}))

(defn- theme-class
  "The class of the editor's text theme, `[:boards [variant :board-text/size
  :font/family]]` printed without punctuation. Original: D7c (memoized gensym)."
  [variant size-key font]
  (let [k [variant size-key font]]
    (or (get @theme-classes k)
        (let [c (str (gensym (str "theme-boards-boards-" variant size-key "font" font)))]
          (swap! theme-classes assoc k c)
          c))))

(defmulti theme-variant
  "The editor theme of an object's text. Original: iM (yL for most types)."
  (fn [object _theme] (object-type object)))

(defmethod theme-variant :default [object theme]
  ;; Original: yL.
  (let [{:keys [color deco]} (get-in object [:data :style])]
    (cond (= :white color) "default"
          (= :light-gray color) (if (= :fill deco) "outline" "default")
          (= :fill deco) (if (theme.model/dark-text? theme color) "monochrome-dark" "monochrome-light")
          :else "outline")))
(defmethod theme-variant :simple-note [_ _] "monochrome-dark")
(doseq [t [:text :mindmap :icon :image :attachment :task]]
  (defmethod theme-variant t [_ _] "default"))

(defn- syntax-vars
  "The CSS variables of the syntax colors (--color-prs-comment …) for text on
  `color` in `theme`, which the tokens of a code block's text use."
  [theme color]
  (into {} (for [[c css] (render/syntax-colors theme (or color :white))] [(str "--color-prs-" c) css])))

(def ^:private search-trigger-color
  "The @ that opened the search menu, until a pick."
  "oklch(62% 0.03 248)")

(def ^:private page-syntax-vars (syntax-vars (theme.model/resolve-theme nil) :white))

(def ^:private editor-board-style
  "The editor's CSS variables (the boards themes share these values)."
  (merge page-syntax-vars {"--color-search-trigger" search-trigger-color"--color-code-line-number" "oklch(0% 0 248 / 30%)" "--color-code-border" "oklch(0% 0 248 / 10%)"
   "--color-text" "oklch(33% 0.029558 248)" "--color-code-line-divider" "oklch(0% 0 248 / 10%)"
   "--color-code-bg" "oklch(90% 0.014 248 / 50%)" :cursor :text "--ideal-text-width" "100%"
   "--color-placeholder" "rgba(41,55,68,0.3)" "--color-code-block-bg" "oklch(90% 0.014 248 / 50%)"
   "--white-space-placeholder" :nowrap}))

(def ^:private pages-theme-vars
  "The colors of the doc editor's theme (pages): the color mode's theme
  tokens, so a doc, its blocks, caret and selection follow the color mode.
  Original: the theme-pages-pages rule (its variables, as the page shows them)."
  {"--callout-colors-blue-bg" "var(--us-bg-callout-blue-3a5b90a9)"
   "--callout-colors-blue-fg" "var(--us-fg-callout-blue-9fafceff)"
   "--callout-colors-brown-bg" "var(--us-bg-callout-brown-b5be021a)"
   "--callout-colors-brown-fg" "var(--us-fg-callout-brown-f7acdebd)"
   "--callout-colors-dark-green-bg" "var(--us-bg-callout-dark-green-8c92ead1)"
   "--callout-colors-dark-green-fg" "var(--us-fg-callout-dark-green-d270c633)"
   "--callout-colors-dark-purple-bg" "var(--us-bg-callout-dark-purple-322face5)"
   "--callout-colors-dark-purple-fg" "var(--us-fg-callout-dark-purple-1a88d102)"
   "--callout-colors-green-bg" "var(--us-bg-callout-green-874cf1ab)"
   "--callout-colors-green-fg" "var(--us-fg-callout-green-6fd8987e)"
   "--callout-colors-orange-bg" "var(--us-bg-callout-orange-0712ebff)"
   "--callout-colors-orange-fg" "var(--us-fg-callout-orange-a885fca1)"
   "--callout-colors-pale-red-bg" "var(--us-bg-callout-pale-red-b38f2471)"
   "--callout-colors-pale-red-fg" "var(--us-fg-callout-pale-red-39df094b)"
   "--callout-colors-purple-bg" "var(--us-bg-callout-purple-6850bc33)"
   "--callout-colors-purple-fg" "var(--us-fg-callout-purple-405bc5ea)"
   "--callout-colors-red-bg" "var(--us-bg-callout-red-d313f877)"
   "--callout-colors-red-fg" "var(--us-fg-callout-red-8d9e653a)"
   "--callout-colors-silver-bg" "var(--us-bg-callout-silver-69845ba3)"
   "--callout-colors-silver-fg" "var(--us-fg-callout-silver-bc3917a5)"
   "--callout-colors-whimsy-blue-bg" "var(--us-bg-callout-whimsy-blue-5fe384fa)"
   "--callout-colors-whimsy-blue-fg" "var(--us-fg-callout-whimsy-blue-03dd0103)"
   "--callout-colors-yellow-bg" "var(--us-bg-callout-yellow-156b1723)"
   "--callout-colors-yellow-fg" "var(--us-fg-callout-yellow-e6138eb6)"
   "--callout-selection-color" "var(--color-selection-blur)"
   "--color-card-bg" "var(--us-bg-card-55ed8e50)"
   "--color-card-border" "var(--us-border-base-1a2a8605)"
   "--color-checklist-border" "var(--us-fg-accent-blue-5536ed72)"
   "--color-checklist-done-bg" "var(--us-fg-accent-gray-6baff86a)"
   "--color-checklist-done-link" "var(--us-fg-accent-blue-5536ed72)"
   "--color-checklist-done-text" "var(--us-fg-subtlest-275828fc)"
   "--color-checklist-hover-bg" "var(--us-bg-checklist-hover-91d11daa)"
   "--color-checklist-todo-bg" "rgba(0,0,0,0)"
   "--color-code-bg" "var(--us-bg-code-35591e51)"
   "--color-code-block-bg" "var(--us-bg-code-35591e51)"
   "--color-code-border" "var(--us-border-code-55180681)"
   "--color-code-line-divider" "var(--us-border-code-55180681)"
   "--color-code-line-number" "var(--us-code-line-number-4ebaf3f3)"
   "--color-cursor" "var(--us-fg-accent-blue-5536ed72)"
   "--color-divider-diamonds" "var(--us-fg-subtler-5522f09d)"
   "--color-divider" "var(--us-border-base-1a2a8605)"
   "--color-highlight-bg" "oklch(80% 0.1551 89 / 25%)"
   "--color-image-border" "var(--us-border-doc-block-50bbd602)"
   "--color-image-caption" "var(--us-fg-subtler-5522f09d)"
   "--color-link-underline-hover" "var(--us-bg-link-underline-hover-f28d13ce)"
   "--color-link-underline" "var(--us-bg-link-underline-137162a5)"
   "--color-link" "var(--us-fg-accent-blue-5536ed72)"
   "--color-nest-bg" "var(--us-bg-nest-0548ef13)"
   "--color-person-chip-bg-hover" "var(--us-bg-chip-hover-758ae646)"
   "--color-person-chip-bg" "var(--us-bg-chip-rest-f5d6dc21)"
   "--color-person-chip-border" "var(--us-border-chip-rest-17ab7e1d)"
   "--color-person-chip-text" "var(--us-fg-chip-rest-2f789d14)"
   "--color-placeholder" "var(--us-fg-subtler-5522f09d)"
   "--color-prs-comment" "var(--us-fg-syntax-comment-4c53014e)"
   "--color-prs-function" "var(--us-fg-syntax-function-360dcbb8)"
   "--color-prs-keyword" "var(--us-fg-syntax-keyword-203ba099)"
   "--color-prs-operator" "var(--us-fg-syntax-operator-e09d970b)"
   "--color-prs-punctuation" "var(--us-fg-syntax-punctuation-a74d987e)"
   "--color-prs-string" "var(--us-fg-syntax-string-4dd64c4b)"
   "--color-prs-symbol" "var(--us-fg-syntax-symbol-f27dbb6e)"
   "--color-prs-variable" "var(--us-fg-syntax-variable-43a74ae2)"
   "--color-quote-text" "var(--us-fg-subtle-ec02c4a4)"
   "--color-ref-bg-hover" "var(--us-bg-ref-hover-24d1cb8f)"
   "--color-ref-bg" "var(--us-bg-ref-rest-3067f19c)"
   "--color-ref-text" "var(--us-fg-ref-rest-980d2791)"
   "--color-search-menu-text" "var(--us-fg-subtlest-275828fc)"
   "--color-selection-blur" "var(--us-bg-selection-blur-7cb5c493)"
   "--color-selection-focus-callout" "var(--us-bg-selection-focus-callout-0532ca40)"
   "--color-selection-focus" "var(--us-bg-selection-focus-843cf768)"
   "--color-spelling-bg" "oklch(60% 0.1775 16 / 10%)"
   "--color-spelling-underline" "var(--us-fg-accent-danger-b6a01cf0)"
   "--color-text" "var(--us-fg-base-3a2db074)"
   "--color-viewport-bg" "var(--us-bg-page-b93984ee)"
   "--quote-colors" "var(--us-bg-quote-1-b3d50fa2), var(--us-bg-quote-2-9442c3e6), var(--us-bg-quote-3-a2295eaa)"
   "--selection-blend-mode" "multiply"
   "--selection-color" "var(--color-selection-blur)"})

(def ^:private comments-theme-vars
  "The colors of a board comment's editor theme (comments-dark): the
  elevated theme tokens of the comment box it is in. A doc's discussion
  takes the pages colors. Original: the theme-comments-comments-dark rule."
  {"--callout-colors-blue-bg" "var(--us-bg-callout-blue-elevated-9c2de294)"
   "--callout-colors-blue-fg" "var(--us-fg-callout-blue-elevated-e7808aca)"
   "--callout-colors-brown-bg" "var(--us-bg-callout-brown-elevated-df16ffb3)"
   "--callout-colors-brown-fg" "var(--us-fg-callout-brown-elevated-e9e4fb2d)"
   "--callout-colors-dark-green-bg" "var(--us-bg-callout-dark-green-elevated-9e02f042)"
   "--callout-colors-dark-green-fg" "var(--us-fg-callout-dark-green-elevated-64fc9cf0)"
   "--callout-colors-dark-purple-bg" "var(--us-bg-callout-dark-purple-elevated-fee2ecd0)"
   "--callout-colors-dark-purple-fg" "var(--us-fg-callout-dark-purple-elevated-6dc58c41)"
   "--callout-colors-green-bg" "var(--us-bg-callout-green-elevated-b12d3a57)"
   "--callout-colors-green-fg" "var(--us-fg-callout-green-elevated-aac05bc8)"
   "--callout-colors-orange-bg" "var(--us-bg-callout-orange-elevated-6f21ed16)"
   "--callout-colors-orange-fg" "var(--us-fg-callout-orange-elevated-8abde509)"
   "--callout-colors-pale-red-bg" "var(--us-bg-callout-pale-red-elevated-77972c8c)"
   "--callout-colors-pale-red-fg" "var(--us-fg-callout-pale-red-elevated-267b2325)"
   "--callout-colors-purple-bg" "var(--us-bg-callout-purple-elevated-ebc6137f)"
   "--callout-colors-purple-fg" "var(--us-fg-callout-purple-elevated-c908df61)"
   "--callout-colors-red-bg" "var(--us-bg-callout-red-elevated-9f2a11e8)"
   "--callout-colors-red-fg" "var(--us-fg-callout-red-elevated-94338c56)"
   "--callout-colors-silver-bg" "var(--us-bg-callout-silver-elevated-50a7fbcc)"
   "--callout-colors-silver-fg" "var(--us-fg-callout-silver-elevated-42c776ae)"
   "--callout-colors-whimsy-blue-bg" "var(--us-bg-callout-whimsy-blue-elevated-1e2db201)"
   "--callout-colors-whimsy-blue-fg" "var(--us-fg-callout-whimsy-blue-elevated-a0894e1a)"
   "--callout-colors-yellow-bg" "var(--us-bg-callout-yellow-elevated-960c99d3)"
   "--callout-colors-yellow-fg" "var(--us-fg-callout-yellow-elevated-a5cf2c71)"
   "--callout-selection-color" "var(--color-selection-blur)"
   "--color-card-bg" "var(--us-bg-card-elevated-acacb895)"
   "--color-card-border" "var(--us-border-base-elevated-cff0c47f)"
   "--color-checklist-border" "var(--us-fg-accent-blue-elevated-1bfd74b1)"
   "--color-checklist-done-bg" "var(--us-fg-accent-gray-elevated-4af35a94)"
   "--color-checklist-done-link" "var(--us-fg-accent-blue-elevated-1bfd74b1)"
   "--color-checklist-done-text" "var(--us-fg-subtlest-elevated-4d4e54ae)"
   "--color-checklist-hover-bg" "var(--us-bg-checklist-hover-elevated-601d4a31)"
   "--color-checklist-todo-bg" "rgba(0,0,0,0)"
   "--color-code-bg" "var(--us-bg-code-elevated-dd38db4b)"
   "--color-code-block-bg" "var(--us-bg-code-elevated-dd38db4b)"
   "--color-code-border" "var(--us-border-code-elevated-a667e0aa)"
   "--color-code-line-divider" "var(--us-border-code-elevated-a667e0aa)"
   "--color-code-line-number" "var(--us-code-line-number-elevated-bf9081ee)"
   "--color-cursor" "var(--us-fg-accent-blue-elevated-1bfd74b1)"
   "--color-divider-diamonds" "var(--us-fg-subtler-elevated-3c229205)"
   "--color-divider" "var(--us-border-base-elevated-cff0c47f)"
   "--color-highlight-bg" "oklch(80% 0.1551 89 / 25%)"
   "--color-image-border" "var(--us-border-subtle-elevated-93bac843)"
   "--color-image-caption" "var(--us-fg-subtler-elevated-3c229205)"
   "--color-link-underline-hover" "var(--us-bg-link-underline-hover-elevated-813c6a19)"
   "--color-link-underline" "var(--us-bg-link-underline-elevated-98fc65fd)"
   "--color-nest-bg" "var(--us-bg-nest-elevated-9fbd4ed0)"
   "--color-person-chip-bg-hover" "var(--us-bg-chip-hover-elevated-5c6549cd)"
   "--color-person-chip-bg" "var(--us-bg-chip-rest-elevated-70375c30)"
   "--color-person-chip-border" "var(--us-border-chip-rest-elevated-9d9c0acf)"
   "--color-person-chip-text" "var(--us-fg-chip-rest-elevated-e04c639a)"
   "--color-placeholder" "var(--us-fg-subtler-elevated-3c229205)"
   "--color-prs-comment" "var(--us-fg-syntax-comment-elevated-766a0b89)"
   "--color-prs-function" "var(--us-fg-syntax-function-elevated-3342fa4d)"
   "--color-prs-keyword" "var(--us-fg-syntax-keyword-elevated-ef9852c1)"
   "--color-prs-operator" "var(--us-fg-syntax-operator-elevated-bf04aafc)"
   "--color-prs-punctuation" "var(--us-fg-syntax-punctuation-elevated-d89ce139)"
   "--color-prs-string" "var(--us-fg-syntax-string-elevated-bdfa4d7a)"
   "--color-prs-symbol" "var(--us-fg-syntax-symbol-elevated-0cdb7366)"
   "--color-prs-variable" "var(--us-fg-syntax-variable-elevated-df42c7ae)"
   "--color-quote-text" "var(--us-fg-subtle-elevated-6097c6e0)"
   "--color-ref-bg-hover" "var(--us-bg-ref-hover-elevated-e4e82d39)"
   "--color-ref-bg" "var(--us-bg-ref-rest-3067f19c)"
   "--color-ref-text" "var(--us-fg-ref-rest-elevated-52095a08)"
   "--color-search-menu-text" "var(--us-fg-subtlest-elevated-4d4e54ae)"
   "--color-selection-blur" "var(--us-bg-selection-blur-elevated-321bbd44)"
   "--color-selection-focus-callout" "var(--us-bg-selection-focus-callout-elevated-0f33f473)"
   "--color-selection-focus" "var(--us-bg-selection-focus-elevated-aeb8de2e)"
   "--color-spelling-bg" "oklch(60% 0.1775 16 / 10%)"
   "--color-spelling-underline" "var(--us-fg-accent-danger-b6a01cf0)"
   "--color-text" "var(--us-fg-base-elevated-88b39708)"
   "--color-viewport-bg" "var(--us-bg-page-b93984ee)"
   "--quote-colors" "var(--us-bg-quote-1-elevated-42ea0d2f), var(--us-bg-quote-2-elevated-aeca7d4b), var(--us-bg-quote-3-elevated-49928d8b)"
   "--selection-blend-mode" "multiply"
   "--selection-color" "var(--color-selection-blur)"
   "--color-link" "var(--us-fg-accent-blue-elevated-1bfd74b1)"})

(def ^:private boards-theme-vars
  "The caret and selection colors of a board object's text editor (the text
  colors are the object's). Original: the theme-boards rule."
  {"--color-cursor" "oklch(60% 0.1489 249)"
   "--color-selection-blur" "var(--us-board-selection-blur-636a6aff)"
   "--color-selection-focus" "var(--us-board-selection-focus-2b43a2de)"
   "--color-selection-focus-callout" "oklch(60% 0.1489 249 / 30%)"
   "--selection-color" "var(--color-selection-blur)"
   "--color-link" "var(--us-board-text-link-a3c0f715)"
   "--color-spelling-underline" "oklch(60% 0.1775 16)"
   "--color-spelling-bg" "oklch(60% 0.1775 16 / 10%)"})

(defn- text-fill
  "The color the object's text is drawn in (the :fill of the first :text in
  its drawing), which the editor's text takes now that the canvas leaves
  the text of the object being edited to it. Original: the --color-text of
  the editor's theme."
  [object color-map]
  ;; (A file card's first text is the white type on its icon: its name has the default color.)
  ;; The drawing holds the light color with its token; the token gives the
  ;; color in the mode in effect, as the canvas draws it. Original:
  ;; editor-text-color (fRg), which binds the color mode.
  (when-not (= :attachment (object-type object))
    (if-let [tok (render/text-token object)]
      (if color-map (color-map tok) tok)
      (some (fn walk [x]
              (when (vector? x)
                (or (when (and (= :text (first x)) (map? (second x)))
                      (let [{:keys [fill data-fill]} (second x)]
                        (or (when (and data-fill color-map) (color-map data-fill)) fill)))
                    (some walk (rest x)))))
            [(get-in object [:data :gfx]) (get-in object [:data :rgfx])]))))

(defn- editor-text-vars
  "The editor's text and placeholder colors for `object`: its text color, and
  that color faded for the placeholder (less on a filled object, ix). Original:
  the editor's css vars (iRg)."
  [object color-map]
  (when-let [c (text-fill object color-map)]
    {"--color-text" c
     "--color-placeholder" (red.color/with-alpha c (if (= :fill (get-in object [:data :style :deco])) 0.4 0.3))}))

(defn- metrics
  "Hidden samples of each block type the editor measures. Original: the
  metrics list (main.js:228500-228540)."
  [content-class only]
  [:div {:aria-hidden true
         :class (str content-class " us-2f32db7d us-e2682575 us-dfd8773e us-3afb1f02 us-14d2eb58 us-29a0b051"
                     " us-a85f9c94 us-a80102e3 us-a8ebea43 us-55dfc0f6 us-beeaed4e")}
   (for [[tag k] [[:li :ul] [:li :ol] [:li :checklist] [:h1 :h1] [:h2 :h2] [:h3 :h3] [:p :p] [:code :code-block]]
         :when (or (nil? only) (some #{k} only))]
     ^{:key k} [tag {:class (if (= :p k) p-class (metrics-classes k))} [:span (str k " metrics")]])])

(defn- scale-ruler [eid]
  [:div {:aria-hidden true
         :class "us-2f32db7d us-e2682575 us-dfd8773e us-3afb1f02 us-14d2eb58 us-29a0b051 us-a85f9c94 us-a80102e3 us-a8ebea43 us-55dfc0f6"}
   [:div {:id (str "scale-ruler-" eid) :class "us-fcab89d6 us-617ef366"}]])

(defn- synthetic-cursor
  "The drawn caret (the editor hides the native one). Original: Oig and the
  display cursor (main.js:297485)."
  [{:keys [left top height]}]
  [:div {:class (str cursor-class " synthetic-cursor")}
   (when height
     [:div {:class (str display-cursor-class " us-794afdcb us-830c48f3 us-29a0b051 us-8f265496 us-3fd75c9d us-dac1988d"
                        " us-e2682575 us-a05c0148 us-1ab12886")
            :role "presentation"
            :style {:border-radius "1px" :left (str left "px") :top (str top "px") :width "2px" :height (str height "px")
                    :transform "rotate(0deg) scale(1, 1)"}}])])

(defn- dom-caret-rect
  "Where the caret is, in the editor's own coordinates (`base`, the
  interactive box), for a font of `font-size`; with :auto (a doc page, whose
  blocks have fonts of their own) the font of the block it is in, and an
  empty block's start where the range has no rect."
  [^js base font-size]
  (let [sel (js/window.getSelection)]
    (when (and base sel (pos? (.-rangeCount sel)))
      ;; The caret is at the selection's focus (the end of a selection made forwards).
      (let [range (if (.-isCollapsed sel)
                    (.getRangeAt sel 0)
                    (doto (js/document.createRange) (.setStart (.-focusNode sel) (.-focusOffset sel)) (.collapse true)))
            auto? (= :auto font-size)
            node (.-startContainer range)
            el (when auto? (some-> (if (= 3 (.-nodeType node)) (.-parentElement node) node) (.closest "[data-block-id]")))
            rects (.getClientRects range)
            r (if (pos? (.-length rects)) (aget rects 0) (.getBoundingClientRect range))
            r (if (and auto? el (not (pos? (.-height r)))) (.getBoundingClientRect el) r)
            font-size (if (and auto? el) (js/parseFloat (.-fontSize (js/getComputedStyle el))) font-size)
            b (.getBoundingClientRect base)
            ratio (if (pos? (.-width b)) (/ (.-offsetWidth base) (.-width b)) 1)]
        (when (and r (pos? (.-height r)) (number? font-size))
          {:left (/ (js/Math.round (* 100 (- (* ratio (- (.-left r) (.-left b))) 1))) 100)
           :top (js/Math.floor (+ (* ratio (- (.-top r) (.-top b))) (/ (- (* ratio (.-height r)) font-size) 2)))
           :height font-size})))))

(def ^:private loading-dot
  [:path {:d "M0,9 L9,0 L18,9 L9,18 z"}])

(defn- link-menu
  "The link menu under the selection: a URL to link it to. Original: the
  insert-link plugin's menu (editor.link.plugin.insert-link). What is typed
  also searches the boards and their texts (editor.link.search) for one to
  link to; the results list shows it loading until something is found.
  With a server, a typed web address also lists the title of its page (the
  link service's enrich, link.enrich), as the first result.
  The search itself is over the items in the app (editor.link.search): in
  server mode the app holds every item of the workspace, so the server's
  index (search.state) is not asked."
  [_vk _object-id box _close!]
  (let [href (:href box)
        query (r/atom (or href ""))
        active (r/atom nil)
        page (r/atom nil)
        timer (atom nil)
        enrich-later! (fn [q]
                        (some-> @timer js/clearTimeout)
                        (reset! page nil)
                        (when (and (api/server-mode?) (link-state/url-like? q))
                          (reset! timer
                                  (js/setTimeout
                                   (fn []
                                     (let [url (link-state/normalize-href q)]
                                       (-> (api/service! "link.enrich" {:url url})
                                           (.then (fn [{:keys [title]}]
                                                    (when (and title (= q @query))
                                                      (reset! page {:kind :page :label title :url url}))))
                                           (.catch (fn [_] nil)))))
                                   500))))]
    (fn [vk object-id {:keys [left top]} close!]
     (let [results (into (if @page [@page] []) (search/search @flow/app-db @query))
           link! (fn [url]
                   (flow/dispatch-sync :editor.link.plugin.insert-link.state/confirm vk object-id url)
                   (close! true))]
    [:div {:class "us-095ad1d2 us-4c8942f4 us-fb929093 us-48e9448f us-29a0b051 us-35a2d29f"
           :style {:left (px left) :height "501px" :top (px top) :width "300px"}}
     [:div {:class "us-1dc007c5 us-5bf337e9 us-702cc24b us-6fad4030 us-095ad1d2 us-4c8942f4 us-4bff2973 us-7a44c297"}
      [:div {:class "us-f24a24a4 us-4bff2973"}
       [:div {:class "us-8a0c13ce us-4becb36e"}
        [:input {:auto-complete "off" :max-length 512 :auto-capitalize "off" :placeholder "Enter a URL or search files\u2026"
                 :default-value href :ref (fn [el] (when (and el href) (js/setTimeout #(.select el))))
                 :class "us-bfb801ec us-37610ffd us-0f159064 us-085988c6 us-e51e4172 us-22e4953a us-5693fab4 us-886c9cf8"
                 :spell-check false :data-fancy-input true :auto-correct "off" :type "search" :auto-focus true
                 :on-change (fn [^js e] (reset! query (.. e -target -value)) (reset! active nil)
                              (enrich-later! (.. e -target -value)))
                 :on-key-down (fn [^js e]
                                (.stopPropagation e)
                                (case (.-key e)
                                  "ArrowDown" (when (seq results)
                                                (.preventDefault e)
                                                (swap! active #(if (nil? %) 0 (min (dec (count results)) (inc %)))))
                                  "ArrowUp" (when (seq results)
                                              (.preventDefault e)
                                              (swap! active #(if (and % (pos? %)) (dec %) nil)))
                                  "Enter" (do (.preventDefault e)
                                              (link! (if-let [i @active] (:url (nth results i)) (.. e -target -value))))
                                  "Escape" (do (.preventDefault e)
                                               (close! false)
                                               (flow/dispatch-sync :editor.link.plugin.insert-link.state/cancel object-id))
                                  nil))}]]
       (when href
         [:button {:tab-index -1 :type "button" :aria-description "Remove link" :data-wc "remove-link" :style {:right "44px"}
                   :class "us-0874e10e us-29a0b051 us-69ddd4de us-21b2f230 us-089367ae us-3965c3a6 us-095ad1d2 us-18c54492 us-53606eab us-a7f9494e us-fe7fd53a us-59efa634 us-dba73715 us-75801d75 us-7d9e7126"
                   :on-mouse-down #(.preventDefault %)
                   :on-click (fn [_]
                               (flow/dispatch-sync :editor.link.plugin.insert-link.state/remove-link vk object-id)
                               (close! true))}
          [:span {:class "us-28e93414"} "Remove link"]
          [common.icon/icon {:icon :link-remove-20 :class "us-013d0d63"}]])
       [:button {:tab-index -1 :type "button" :aria-description "Cancel"
                 :class "us-0874e10e us-29a0b051 us-69ddd4de us-21b2f230 us-089367ae us-3965c3a6 us-095ad1d2 us-18c54492 us-53606eab us-a7f9494e us-fe7fd53a us-59efa634 us-dba73715 us-75801d75 us-7d9e7126"
                 :on-mouse-down #(.preventDefault %)
                 :on-click (fn [_]
                             (close! false)
                             (flow/dispatch-sync :editor.link.plugin.insert-link.state/cancel object-id))}
        [:span {:class "us-28e93414"} "Cancel"]
        [common.icon/icon {:icon :close-16 :class "us-013d0d63"}]]]
      [:div {:class "us-24ea800e us-1f455b90 us-cb974c54"}
       (if (seq results)
         [:div {:class "us-095ad1d2 us-4c8942f4" :role "listbox"}
          (for [[i {:keys [kind label url]}] (map-indexed vector results)]
            ^{:key i}
            [:button {:type "button" :role "option" :aria-selected (= i @active) :data-kind (name kind)
                      :class "us-095ad1d2 us-18c54492 us-29a0b051"
                      :style {:padding "6px 12px" :text-align "left" :width "100%" :cursor "pointer"
                              :background (when (= i @active) "rgba(255,255,255,0.12)")}
                      :on-mouse-down #(.preventDefault %)
                      :on-click (fn [_] (link! url))}
             [:span {:class "us-28e93414"} label]])]
         [:div {:class "us-095ad1d2 us-18c54492 us-53606eab us-4c8942f4 us-3440294c"}
          [:div {:class "us-c81d7389 us-7230931e us-18c54492 us-095ad1d2 us-53606eab us-44a0e978 us-4286499f"
                 :aria-live "polite" :role "status" :aria-label "Loading\u2026" :style {:gap "4px"}}
           (for [d ["0s" "0.33s" "0.67s"]]
             ^{:key d} [:svg {:class "us-8c73a160" :fill "currentColor" :height 12 :width 12 :view-box "0 0 18 18"
                              :preserve-aspect-ratio "xMidYMid" :style {:animation-delay d}}
                        loading-dot])]])]]]))))

(def ^:private unfocused-class (str (gensym "unfocused")))

(defn- round2 [v] (/ (js/Math.round (* v 100)) 100))

(defn- selection-rects
  "The rects of the text from `start` to `end`, in the editor's own
  coordinates."
  [^js base ^js content start end]
  (let [a (dom-point content start) f (dom-point content end)]
    (when (and base a f)
      (let [range (js/document.createRange)
            b (.getBoundingClientRect base)
            ratio (if (pos? (.-width b)) (/ (.-offsetWidth base) (.-width b)) 1)]
        (.setStart range (first a) (second a))
        (.setEnd range (first f) (second f))
        ;; (A text's rect and its element's are the same: one is drawn.)
        (distinct
         (for [^js r (array-seq (.getClientRects range))
              ;; (Nor the empty one at the start of a node.)
              :when (> (.-width r) 0.5)]
          {:left (round2 (* ratio (- (.-left r) (.-left b)))) :top (round2 (* ratio (- (.-top r) (.-top b))))
           :width (round2 (* ratio (.-width r))) :height (round2 (* ratio (.-height r)))}))))))

(defn- link-caret
  "The caret drawn while the link menu is open: at the end of the selection (`link-box`'s
  :selection rects), as tall as its line."
  [link-box]
  (when-let [{:keys [left top width height]} (last (:selection link-box))]
    {:left (- (+ left width) 1) :top top :height height}))

(defn- selection-start-box
  "Where the selection starting at `pos` is, in the editor's own
  coordinates (`base`, the interactive box): the link menu opens under it."
  [^js base ^js content pos]
  (when-let [[node off] (and base content (dom-point content pos))]
    (let [range (js/document.createRange)]
      (.setStart range node off)
      (.collapse range true)
      (let [rects (.getClientRects range)
            r (if (pos? (.-length rects)) (aget rects 0) (.getBoundingClientRect range))
            b (.getBoundingClientRect base)
            ratio (if (pos? (.-width b)) (/ (.-offsetWidth base) (.-width b)) 1)]
        {:left (* ratio (- (.-left r) (.-left b)))
         :top (+ (* ratio (- (.-top r) (.-top b))) (* ratio (.-height r)) -3)}))))

(defn- checks-first?
  "Whether the page's first editor for `object` checks spelling before
  marking its blocks (not text objects and mind map nodes). See the mount
  effect in editor*."
  [object]
  (not (#{:text :mindmap} (object-type object))))

(defonce ^{:private true
           :doc "Whether an editor has opened since the page loaded: the first
  one's spelling plugin checks once before marking its blocks (and again
  after the dictionary loads)."}
  opened? (atom false))

(defn- drop-outside-anchor!
  "A shift-press extends the page's selection from its anchor: when that anchor is outside the
  editor (in a search field, say), the selection would start out there, with the editor focused
  and no caret in it. The press then places the caret, as a plain press does."
  [^js e]
  (when (.-shiftKey e)
    (let [sel (js/getSelection)]
      (when (and sel (pos? (.-rangeCount sel)) (not (.contains (.-currentTarget e) (.-anchorNode sel))))
        (.removeAllRanges sel)))))

(defn- editor*
  "Original: VQg. A doc's editor holds `extra` (hiccup) after its text: the
  discussion."
  [vk object & [extra]]
  (let [props {:item-id (:item-id object) :viewport-key vk}
        editor-id (:item-id object)
        content-ref (react/use-ref nil)
        ;; The selection waiting to be placed is in the db (editor.core.views.input/pending); this
        ;; reads and writes it as an atom would.
        pending-caret (react/use-ref nil)
        restore-ref (react/use-ref nil)
        ;; The selection the editor last put in the DOM ({:anchor :focus}), until the user moves it
        ;; (a key, the pointer, composing). Drawing the text again can take the browser's selection
        ;; off it (to the start of the block) with nothing left to place it, as when a remote change
        ;; renders a moment after the caret was placed: the selection is put back.
        placed-ref (react/use-ref nil)
        mounted (react/use-ref false)
        table? (= :fresh-table (object-type object))
        underlined-ref (react/use-ref nil)
        interactive-ref (react/use-ref nil)
        typewriter-prev (react/use-ref nil)
        [cursor set-cursor!] (react/use-state nil)
        [ime-version set-ime-version!] (react/use-state 0)
        [_ set-spell-version!] (react/use-state 0)
        [link-box set-link-box!] (react/use-state nil)
        open-link! (fn [anchor focus]
                     (let [[start end] (input/ordered (input/object @flow/app-db vk (:item-id object))
                                                      anchor focus)]
                       (flow/dispatch-sync :editor.link.plugin.insert-link.state/open (:item-id object) anchor focus)
                       (set-link-box! (assoc (selection-start-box (.-current interactive-ref) (.-current content-ref) start)
                                             ;; (What a cancel gives back: the selection, forwards, as the original.)
                                             :range {:anchor start :focus end}
                                             :href (link-state/href-at (input/object @flow/app-db vk (:item-id object)) anchor focus)
                                             :selection (selection-rects (.-current interactive-ref) (.-current content-ref) start end)))))
        close-link! (fn [confirmed?]
                      (let [range (:range link-box)]
                        (set-link-box! nil)
                        (when-let [el (.-current content-ref)]
                          (.focus el)
                          (if confirmed?
                            (caret-after! (.-current pending-caret))
                            (some->> (or range (:last-selection (flow/sub @flow/app-db :editor.link.plugin.insert-link.state/menu (:item-id object))))
                                     (place-caret! el))))))
        font-size (:font-size (editor/text-style object))
        ;; Mistakes found in a block's text as it is now (ones of text since
        ;; changed are stale).
        spelled (<sub :editor.spelling.state/mistakes editor-id)
        typed @typed-at
        underlined (into {} (for [[id block] (get-in object [:data :content])
                                  :let [{:keys [text mistakes]} (get spelled id)
                                        mistakes (remove (fn [{:keys [start end]}]
                                                           (and typed (= id (first typed)) (<= start (second typed) end)))
                                                         mistakes)]
                                  :when (and (seq mistakes) (= text (layout/block-text block)))]
                              [id (vec mistakes)]))]
    (when-not (.-current mounted)
      ;; (Text objects and mind map nodes check after marking even then.)
      (set! (.-current mounted) (if (or @opened? (not (checks-first? object))) true :first))
      (reset! opened? true))
    (<sub ::editor/editor-context editor-id vk)
    ;; Underlining words rebuilds the text's elements, which takes the caret
    ;; with them: the selection is put back after the render.
    (set! (.-current pending-caret) (pending-ref editor-id))
    (when-not (= underlined (.-current underlined-ref))
      (set! (.-current underlined-ref) underlined)
      (when-not @(.-current pending-caret)
        (when-let [[a f] (some-> (.-current content-ref) dom-selection)]
          (set! (.-current restore-ref) {:anchor a :focus f}))))
    (react/use-effect
     (fn []
       ;; (A comment draft's editor starts quietly, and so does a table cell's,
       ;; whose editor was ready when the cell took the focus.)
       (if (or (:draft-id vk) table?)
         (swap! flow/app-db editor/initialize props)
         (flow/dispatch-sync ::editor/initialize props))
       (let [el (.-current content-ref)
             draft? (some? (:draft-id vk))
             ;; A doc opened again doesn't take the keyboard until its text is clicked: only a new
             ;; doc (no text yet) does, or one opened at a block. Original: the page editor's
             ;; :auto-focus, true for an item just made.
             take-focus? (and (not draft?)
                              (or (not (:page? vk)) (:text-options vk)
                                  (flow/sub @flow/app-db :board.input.state/focus-block)
                                  (every? (comp empty? layout/block-text val) (get-in object [:data :content]))))
             remark-frame (atom nil)
             ;; A cell's editor is the one the cell had ready: it measures and
             ;; takes the keyboard without the events of a mount, and engages.
             fire (if table?
                    (fn [event & args] (swap! flow/app-db #(apply flow/apply-event % event args)))
                    flow/dispatch)]
         ;; The original editor's mount sequence: measure, focus, spellcheck.
         ;; A doc's editor has the full plugins, with the emoji plugin.
         (when (or (:page? vk) (:draft-id vk)) (flow/dispatch :common.reactions.state.emoji/load-emojis))
         (when-not table? (flow/dispatch :editor.selection.state/set-first-click-has-happened editor-id false))
         (swap! content-els assoc editor-id el)
         ;; A comment draft takes the keyboard before it measures, with its caret
         ;; at the end of the text. Original: the draft editor's mount
         ;; (set-dom-focus, move-to-document-end, engage-editor, scroll-to).
         (when (and el draft?)
           (.focus el)
           (when-let [pos (last-position object)] (place-caret! el pos))
           (flow/dispatch :editor.core.state.focus/set-dom-focus editor-id true)
           (flow/dispatch :editor.selection.move/move-to-document-end vk editor-id)
           (flow/dispatch :editor.core.state.focus/engage-editor editor-id)
           (flow/dispatch :editor.core.state.focus/set-focus-dom-input-on-update editor-id false)
           (flow/dispatch :editor.selection.state/scroll-to editor-id :cursor))
         (fire :editor.core.state.dimensions/update-dims editor-id
               (assoc (measure-blocks el)
                      :editor-rect (some-> el .getBoundingClientRect (as-> r {:x (.-x r) :y (.-y r) :width (.-width r)
                                                                              :height (.-height r)}))))
         (fire :editor.plugin.hooks/on-first-measure editor-id)
         (when el
           (when take-focus?
             (.focus el)
             (if (= :all (flow/sub @flow/app-db :board.input.state/autoselect))
               ;; From the start of the text to its end, in its text nodes: the caret is at the
               ;; end, and an empty text is a caret before its placeholder. Original: select-all
               ;; of the editor's model, put in the DOM.
               (let [first-id (some-> (sort-by (comp str :idx val) (get-in object [:data :content])) first key)
                     end (last-position object)]
                 (if (and first-id end)
                   (place-caret! el {:anchor [first-id 0] :focus end})
                   (doto (js/window.getSelection) (.selectAllChildren el))))
               (when-let [pos (if-let [block-id (flow/sub @flow/app-db :board.input.state/focus-block)]
                                [block-id (count (layout/block-text (get-in object [:data :content block-id])))]
                                ;; An object whose text is kept elsewhere (a card's title) has no
                                ;; blocks of its own yet: the caret goes before the placeholder
                                ;; of the block the editor shows.
                                (or (last-position object)
                                    (some-> (.querySelector el "[data-block-id]") (.getAttribute "data-block-id") uuid (vector 0))))]
                 (place-caret! el pos)))
             (fire :editor.core.state.focus/request-focus editor-id))
           (if (= :first (.-current mounted))
             (do (fire :editor.spelling.state/spellcheck-dirty-blocks editor-id)
                 (fire :editor.spelling.state/mark-all-blocks-dirty editor-id))
             (do (fire :editor.spelling.state/mark-all-blocks-dirty editor-id)
                 (fire :editor.spelling.state/spellcheck-dirty-blocks editor-id)))
           (when take-focus?
             (fire :editor.core.state.focus/set-dom-focus editor-id true)
             (fire :editor.selection.dom/sync-selection! editor-id)
             (fire :editor.core.state.focus/set-focus-dom-input-on-update editor-id false))
           ;; The cell in input mode: its editor takes the keyboard.
           (when table? (flow/dispatch :editor.core.state.focus/engage-editor editor-id))
           ;; A cell started by typing on it begins with that character.
           (when-let [text (get-in @flow/app-db [:common.table.editor.state/first-text editor-id])]
             (swap! flow/app-db update :common.table.editor.state/first-text dissoc editor-id)
             (when-let [[a f] (selection-now el (.-current pending-caret))]
               (flow/dispatch-sync ::input/insert-replacement-text! vk editor-id a f text)
               (caret-after! (.-current pending-caret))))
           ;; Once the editor has rendered again (after the context bar measures),
           ;; its blocks are checked again (and, in the page's first editor, marked
           ;; again first). In the original this is the spellcheck sub (G_d)
           ;; re-running before the plugin's dictionary version catches up.
           (reset! remark-frame
                   (js/requestAnimationFrame
                    (fn []
                      (when (= :first (.-current mounted))
                        (fire :editor.spelling.state/mark-all-blocks-dirty editor-id))
                      (fire :editor.spelling.state/spellcheck-dirty-blocks editor-id)))))
         (fn []
           (some-> @remark-frame js/cancelAnimationFrame)
           ;; The spelling plugin's pending check goes with the editor.
           (flow/cancel-debounced! :editor.spelling.state/spellcheck-dirty-blocks)
           (swap! content-els dissoc editor-id)
           ;; (A comment draft's editor goes quietly, and so does a table cell's.)
           (if (or (:draft-id vk) table?)
             (swap! flow/app-db editor/teardown props)
             (flow/dispatch-sync ::editor/teardown props)))))
     ;; A table's editor starts over when it moves to another cell.
     #js [(str (:item-id object)) (str (get-in object [:data :edit-cell]))])
    ;; A doc's text size and width are its theme: the editor measures its blocks
    ;; again when they change (the original mounts the editor over the new theme).
    (let [size-key (when (:page? vk) (pr-str (<sub (text-metrics-sub vk))))
          measured-for (react/use-ref size-key)]
      (react/use-effect
       (fn []
         (when (and size-key (not= size-key (.-current measured-for)))
           (set! (.-current measured-for) size-key)
           (let [el (.-current content-ref)]
             (flow/dispatch :common.reactions.state.emoji/load-emojis)
             (when el
               (flow/dispatch :editor.core.state.dimensions/update-dims editor-id
                              (assoc (measure-blocks el)
                                     :editor-rect (some-> el .getBoundingClientRect
                                                          (as-> r {:x (.-x r) :y (.-y r) :width (.-width r) :height (.-height r)})))))))
         js/undefined)
       #js [size-key]))
    ;; The synthetic caret follows the DOM selection.
    (react/use-effect
     (fn []
       (let [;; The selection as the user last left it (or an edit placed it).
             good (atom nil)
             ;; The drawn caret where the selection is now. (The selection in a field of the
             ;; editor's own, the block menu's search line, leaves it where it was in the text.)
             redraw-cursor! #(let [c (when-not (let [^js n (some-> (js/window.getSelection) .-anchorNode)
                                                     ^js el (if (= 1 (some-> n .-nodeType)) n (some-> n .-parentElement))]
                                                 ;; (A table's cells have their own caret; on the table as a
                                                 ;; whole there is none, as in the original.)
                                                 (or (some-> el (.closest "[data-wc=table-block]"))
                                                     ;; (Nor on a block that isn't text, which is
                                                     ;; selected as a whole: an embed, a picture.)
                                                     (when-let [[_ [id]] (some-> (.-current content-ref) dom-selection)]
                                                       (input/atomic-tags
                                                        (get-in (input/object @flow/app-db vk (:item-id object))
                                                                [:data :content id :tag])))))
                                       (dom-caret-rect (.-current interactive-ref) (if (:page? vk) :auto font-size)))
                                   elsewhere? (let [^js sel (js/window.getSelection)
                                                    content (.-current content-ref)]
                                                (and (:page? vk) content sel (.-anchorNode sel)
                                                     (not (.contains content (.-anchorNode sel)))))]
                               (when-not elsewhere? (set-cursor! (fn [old] (if (= old c) old c))))
                               c)
             observer (js/MutationObserver.
                       (fn [^js records]
                         (let [content (.-current content-ref)
                               target (or (.-current placed-ref) @good)
                               sel (js/window.getSelection)
                               ;; (Only the text drawn again takes the selection off: a block's style or
                               ;; class changing, a hover, does not, and the selection may have just
                               ;; been moved by a key before its event says so.)
                               redrawn? (some #(not= "attributes" (.-type ^js %)) (array-seq records))]
                           (cond
                             (not redrawn?) nil
                             (and content target (not @(.-current pending-caret))
                                  (reset-to-start? (dom-selection content) target))
                             (place-caret! content target)
                             ;; The editor had the keyboard before it had any text to put the
                             ;; caret in (a card's title comes in as the editor starts): the
                             ;; caret goes in now, as the original's is at the text's start.
                             (and content (not target) (not (:page? vk)) (= content js/document.activeElement)
                                  (= content (.-anchorNode sel)) (.-isCollapsed sel))
                             (when-let [pos (dom-selection content)] (place-caret! content (first pos))))
                           ;; The text drawn again can move the caret's line (a block put before
                           ;; it) with no change of the selection: the caret follows.
                           (redraw-cursor!))))
             update! #(let [c (redraw-cursor!)]
                        ;; Typewriter mode (focus mode): the text scrolls by as far as
                        ;; the caret moved, which keeps it where it was on the screen.
                        ;; Original: the zen mode plugin's scroller (RYf).
                        (if (and (:page? vk) c
                                 (flow/sub @flow/app-db :page.zen-mode.state/typewriter-active? (:item-id object)))
                          ;; (And the caret's line is kept at the middle of the page: the
                          ;; original's scroll of the cursor to the center, gvd :center.)
                          (let [^js base (.-current interactive-ref)
                                ^js viewport (some-> base (.closest "[data-wc=page-viewport]"))]
                            (when (and viewport (not= (.-current typewriter-prev) (:top c)))
                              (let [vr (.getBoundingClientRect viewport)
                                    line-mid (+ (.-top (.getBoundingClientRect base)) (:top c) (/ (:height c) 2))
                                    d (js/Math.round (- line-mid (+ (.-top vr) (/ (.-height vr) 2))))]
                                (when-not (zero? d) (.scrollBy viewport #js {:top d :behavior "instant"}))))
                            (set! (.-current typewriter-prev) (:top c)))
                          (set! (.-current typewriter-prev) nil))
                        ;; The context bar's text controls act on the selection.
                        (when-let [[a f] (let [now (selection-now (.-current content-ref) (.-current pending-caret))
                                               placed (.-current placed-ref)]
                                           (if (reset-to-start? now placed)
                                             ;; Moved by drawing the text, not by the user: put back.
                                             (do (place-caret! (.-current content-ref) placed) nil)
                                             now))]
                          (reset! good {:anchor a :focus f})
                          ;; The selection moved on: the word typed is checked.
                          (when (and @typed-at (not= f @typed-at))
                            (reset! typed-at nil)
                            ;; The caret moved on: what is typed next is another step to undo.
                            (flow/dispatch :editor.core.state.undo/reg-checkpoint vk (:item-id object))
                            (set-spell-version! inc))
                          (swap! flow/app-db (fn [db] (hooks/run hooks/on-selection-changed-hook db (:item-id object))))
                          ;; The selection's measures follow it (selection rects, the
                          ;; rects of its ends, how the focus reads).
                          (let [m (merge {:selection-rects nil :cursor-anchor-rects nil :cursor-focus-rects nil}
                                         (select-keys (measure-blocks (.-current content-ref))
                                                      [:selection-rects :cursor-anchor-rects :cursor-focus-rects :measured-orientation]))]
                            (when (not= m (select-keys (get-in @flow/app-db [:editor.core.state.dimensions/dims (:item-id object)]) (keys m)))
                              (swap! flow/app-db dimensions/update-dims (:item-id object) m)))
                          (swap! flow/app-db input/set-selection (:item-id object) a f)
                          ;; The menu of the mention of an item follows the caret.
                          (swap! flow/app-db display-as-state/selection-changed (:item-id object) vk a f)
                          (swap! flow/app-db link-bubble-state/selection-changed (:item-id object) vk a f)))]
         (reset! selection-dom/current
                 {:object-id (:item-id object)
                  :place-caret! (fn []
                                  (some-> (.-current content-ref) .focus)
                                  (caret-after! (.-current pending-caret)))
                  ;; Where the selection is now (the DOM's, or what an edit left to place).
                  :selection (fn []
                               (let [placed (.-current placed-ref)
                                     now (selection-now (.-current content-ref) (.-current pending-caret))]
                                 ;; (A selection the browser reset to the start of a block is the one placed.)
                                 (if (reset-to-start? now placed)
                                   [(:anchor placed) (:focus placed)]
                                   now)))
                  :open-link! (fn [] (when-let [[a f] (selection-now (.-current content-ref) (.-current pending-caret))]
                                       (open-link! a f)))
                  :edit! (fn [event]
                           (bar-freeze/unfreeze! (:file-id vk))
                           (when-let [[a f] (selection-now (.-current content-ref) (.-current pending-caret))]
                             (apply flow/dispatch-sync (conj event a f))
                             (when (map? (input/caret @flow/app-db))
                               (caret-after! (.-current pending-caret)))))})
         (update!)
         (js/document.addEventListener "selectionchange" update!)
         ;; Drawing the text again can take the selection off it at once, before the selection event
         ;; (and before a key typed meanwhile reads it): it is put back as soon as the text is drawn.
         (when-let [content (.-current content-ref)]
           (.observe observer content #js {:childList true :subtree true :characterData true
                                             ;; (A block indented or turned into another kind moves the caret too.)
                                             :attributes true :attributeFilter #js ["style" "class"]}))
         #(do (js/document.removeEventListener "selectionchange" update!)
              (.disconnect observer)
              (swap! selection-dom/current (fn [cur] (when-not (= (:object-id cur) (:item-id object)) cur)))
              (swap! flow/app-db (fn [db] (-> db (input/clear-selection (:item-id object))
                                              (input/set-pending (:item-id object) nil)))))))
     #js [(str (:item-id object)) font-size])
    ;; Native beforeinput: React's onBeforeInput carries no inputType.
    (react/use-effect
     (fn []
       (when-let [el (.-current content-ref)]
         (let [h #(on-before-input vk (:item-id object) content-ref (.-current pending-caret) %)
               ;; The user moves the selection: what was placed no longer holds.
               unplace (fn [_] (set! (.-current placed-ref) nil))
               user-input-events ["keydown" "mousedown" "touchstart" "compositionstart"]
               ;; IME composition: the browser composes in the DOM; the
               ;; composed text then replaces the selection it started on.
               copy #(on-copy vk (:item-id object) content-ref (.-current pending-caret) false %)
               cut #(on-copy vk (:item-id object) content-ref (.-current pending-caret) true %)
               paste #(on-paste vk (:item-id object) content-ref (.-current pending-caret) %)
               hover-timer (atom nil)
               ;; Resting the pointer on a misspelled word opens its menu; so does
               ;; a right click.
               over (fn [^js e]
                      (when-let [span (some-> e .-target (.closest "[data-spell-start]"))]
                        (some-> @hover-timer js/clearTimeout)
                        (reset! hover-timer (js/setTimeout #(open-spelling-menu! vk (:item-id object) span) 500))))
               out (fn [_] (some-> @hover-timer js/clearTimeout) (spell-menu/schedule-close!))
               context (fn [^js e]
                         (when-let [span (some-> e .-target (.closest "[data-spell-start]"))]
                           (.preventDefault e)
                           (open-spelling-menu! vk (:item-id object) span)))
               composing (atom nil)
               start #(reset! composing (selection-now (.-current content-ref) (.-current pending-caret)))
               end (fn [^js e]
                     (let [[a f] @composing
                           text (.-data e)]
                       (reset! composing nil)
                       (set-ime-version! inc)
                       (when (and a (seq text))
                         (flow/dispatch-sync ::input/insert-replacement-text! vk (:item-id object) a f text)
                         (caret-after! (.-current pending-caret)))))]
           (.addEventListener el "beforeinput" h)
           ;; The editor has the keyboard (its mount took it) and takes input now: what was
           ;; typed while it mounted goes in first.
           ;; (Not in this effect: the insert renders at once, which React refuses inside a
           ;; render or commit (a flushSync elsewhere mounts this editor); a microtask is still
           ;; before the next key.)
           (let [type! (fn [] (type-early-keys! (:item-id object)
                                                (fn [text] (h #js {:inputType "insertText" :data text :preventDefault (fn [])}))))]
             (if (= el js/document.activeElement)
               (js/queueMicrotask #(when (= el js/document.activeElement) (type!)))
               ;; (The mount puts the keyboard and the caret there in its own effect.)
               (js/requestAnimationFrame #(when (= el js/document.activeElement) (type!)))))
           (doseq [e user-input-events] (.addEventListener el e unplace true))
           (.addEventListener el "mouseover" over)
           (.addEventListener el "mouseout" out)
           (.addEventListener el "contextmenu" context)
           (.addEventListener el "copy" copy)
           (.addEventListener el "cut" cut)
           (.addEventListener el "paste" paste)
           (.addEventListener el "compositionstart" start)
           (.addEventListener el "compositionend" end)
           #(do (.removeEventListener el "beforeinput" h)
                (doseq [e user-input-events] (.removeEventListener el e unplace true))
                (.removeEventListener el "mouseover" over)
                (.removeEventListener el "mouseout" out)
                (.removeEventListener el "contextmenu" context)
                (some-> @hover-timer js/clearTimeout)
                (.removeEventListener el "copy" copy)
                (.removeEventListener el "cut" cut)
                (.removeEventListener el "paste" paste)
                (.removeEventListener el "compositionstart" start)
                (.removeEventListener el "compositionend" end)))))
     ;; A table's editor starts over when it moves to another cell.
     #js [(str (:item-id object)) (str (get-in object [:data :edit-cell]))])
    (react/use-layout-effect
     (fn []
       (when-let [pos (or @(.-current pending-caret) (.-current restore-ref))]
         (reset! (.-current pending-caret) nil)
         (set! (.-current restore-ref) nil)
         (some-> (.-current content-ref) (place-caret! pos))
         ;; Where the browser has it now: until the user moves it, that is where it stays (see `update!`).
         (set! (.-current placed-ref)
               (when-let [[a f] (some-> (.-current content-ref) dom-selection)] {:anchor a :focus f})))
       js/undefined)
     ;; After every render.
     js/undefined)
    (if (or (:page? vk) (:draft-id vk))
      (let [comment? (:draft-id vk)
            ;; Names as the original's: the item and its pane; the theme's name ends in a number.
            theme-cls (if comment? "theme-pages-pages-light" "theme-pages-pages-light-m1")
            content-cls (str theme-cls "-content")
            eid (if (and (not comment?) (:pane-id vk))
                  (str (:item-id object) "-" (name (:pane-id vk)))
                  (str "page-" (:item-id object)))
            ;; (A doc of its title and the empty paragraph that ends every doc.)
            only-title? (and (not comment?)
                             (let [blocks (get-in object [:data :content])]
                               (and (<= (count blocks) 2)
                                    (every? (fn [[_ b]] (or (= :title (:tag b))
                                                            (and (= :p (:tag b :p)) (empty? (layout/block-text b)))))
                                            blocks))))
            reorder-handlers (reorder-views/handlers vk content-ref)
            pointer-handlers (block-button/pointer-handlers content-ref)
            note? (contains? #{:note :task} (:text-options vk))
            page-metrics (when (or (not comment?) note?) (<sub (text-metrics-sub vk)))
            typewriter? (when-not comment? (<sub :page.zen-mode.state/typewriter-active? (:item-id object)))
            paragraph-focus? (when-not comment? (<sub :page.zen-mode.state/paragraph-focus-active? (:item-id object)))
            focused-ids (when paragraph-focus?
                          (let [{:keys [anchor focus]} (<sub ::input/selection)
                                o (when (and anchor focus) (input/object @flow/app-db vk (:item-id object)))]
                            (if o
                              (let [[start end] (input/ordered o anchor focus)
                                    blocks (map first (input/sorted-blocks o))]
                                (->> blocks (drop-while #(not= % (first start))) (take-while #(not= % (first end)))
                                     (concat [(first end)]) (filter some?)))
                              [])))
            ;; Typewriter mode turned on: the caret's line goes to the middle at once; the text at
            ;; another size or width: the caret is drawn where the text took it (the selection's
            ;; handler does both).
            _ (react/use-effect
               (fn []
                 (js/requestAnimationFrame #(js/document.dispatchEvent (js/Event. "selectionchange")))
                 js/undefined)
               #js [(boolean typewriter?) (pr-str page-metrics)])]
        [:div {:data-wc (if comment? "editor-comment" "editor-page")
               :on-key-down #(on-key-down vk object content-ref (.-current pending-caret) open-link! %)
               :on-mouse-down #(do (drop-outside-anchor! %) (reset! goal-x nil) (reset! (.-current pending-caret) nil))
               :id (str "editor-" eid)
               :class (str theme-cls " contextbar-theme-pages " drop-zone-class " " (when link-box unfocused-class) " us-44a0e978")
               :style (merge editor-board-style (if (and comment? (not (:page? vk)) (not= :pages (:theme vk))) comments-theme-vars pages-theme-vars)
                             {"--ideal-text-width" "700px"}
                             (when page-metrics (page-vars page-metrics)))}
         ;; The rules the editor's plugins add (plugin-css).
         [:style (plugin-views/rules->css theme-cls (plugin-views/css-of (:item-id object)))]
         [:style (str (page-rules theme-cls content-cls) (when-not comment? (page-layout-rules content-cls)))]
         [reorder-views/styles content-cls]
         ;; Paragraph focus (focus mode): the blocks beside the ones with the
         ;; selection dim. Original: the zen-mode plugin's block styles (Htd).
         (when (and (not comment?) paragraph-focus? (seq focused-ids))
           [:style (str "." content-cls " [data-block-id]"
                        (apply str (for [id focused-ids] (str ":not([data-block-id=\"" id "\"])")))
                        "{opacity:.4}")])
         ;; The text a comment is on is lit while its thread is open (or resolved
         ;; ones show). Original: the comment tags' styles.
         (when-not comment?
           (let [tags (<sub :editor.blockument.comment.state/comment-tags (:item-id object))]
             (when (seq tags)
               [:style (str (apply str (interpose "," (for [t tags] (str "." content-cls " [data-comment-tag=\"" t "\"]"))))
                            "{background:oklch(80% 0.1551 89 / 25%);border-radius:2px;cursor:pointer}")])))
         [:div {:class (if comment? (cx interactive-class (css :position :relative :min-height "100%")) (cx interactive-class "us-4bff2973 us-44a0e978"))
                :data-wc "editor-interactive-content"}
          [:div {:class (if comment? (cx interactive-dom-class (css :min-height "100%")) (cx interactive-dom-class "us-44a0e978"))
                 :data-wc "editor-interactive-content-wrapper"
                 :id (str "interactive-" eid)
                 :ref #(set! (.-current interactive-ref) %)
                 :style {:line-height (if (and comment? (not note?)) "22px" "var(--page-lh, 26px)") :font-style :normal
                         :font-size (if (and comment? (not note?)) "16px" "var(--page-fs, 18px)") :font-weight :normal
                         :font-family layout/font-family}}
           [:div {:class (if comment? (css :min-height "100%") "us-44a0e978")}
            [:div {:class (if comment?
                            (str content-class " " (css :outline-style :none :min-height "100%") " " content-cls)
                            (str content-class " us-3965c3a6 us-44a0e978 " content-cls " us-1aef13be us-ead1f97b"))
                   :ref #(set! (.-current content-ref) %)
                   :content-editable true
                   :on-mouse-move (:on-mouse-move pointer-handlers)
                   :on-mouse-leave (:on-mouse-leave pointer-handlers)
                   :on-drag-over (:on-drag-over reorder-handlers)
                   :on-drop (:on-drop reorder-handlers)
                   ;; Back in the text after the bar let go of it, or clicked in a doc opened
                   ;; again (which doesn't take the keyboard as it opens): the editor has it now.
                   :on-focus #(when-not (flow/sub @flow/app-db :editor.core.state.focus/dom-focus? (:item-id object))
                                (flow/dispatch :editor.core.state.focus/request-focus (:item-id object))
                                (flow/dispatch :editor.core.state.focus/set-dom-focus (:item-id object) true))
                   :suppress-content-editable-warning true
                   :data-slate-editor true
                   :id (str "content-" eid)
                   :spell-check false
                   :style (if comment?
                           {:caret-color :transparent :padding "7px 10px" :min-height "44px"}
                           (cond-> {:caret-color :transparent}
                             ;; Focus mode's typewriter: room above and below for the caret's line to
                             ;; stay at the middle of the page. Original: zen mode's padding.
                             typewriter? (assoc :padding "50vh 65px")))}
             ^{:key ime-version} [:<> (blocks-view object eid font-size underlined)]]
            (when only-title?
              [:div {:class "page-empty-hint" :content-editable false
                     :style {:width "var(--ideal-text-width)" :margin "0 auto" :position :absolute :left 0 :right 0 :top "138px"
                             :color "var(--us-fg-subtler-5522f09d)" :pointer-events :none :user-select :none
                             :font-size "var(--page-fs)" :line-height "var(--page-lh)"}}
               "Press"
               [:span {:style {:display :inline-block :margin "0 10px" :padding "0 5px" :border-radius "4px"
                               :font-size "16px" :line-height "27px" :background "var(--us-bg-accent-gray-95ac46c9)"}} "Enter"]
               "to continue with an empty page, or "
               [:a {:style {:color "var(--us-fg-accent-blue-5536ed72)" :pointer-events :auto}} "choose a template"]])
            extra]
           [scale-ruler eid]
           [metrics content-cls nil]
           ;; While the link menu has the focus, the selection is drawn, with the caret at its end.
           ;; Original: the unfocused editor's selection (Quf: its rects a pixel lower, Puf).
           [synthetic-cursor (if link-box (link-caret link-box) cursor)]
           (when-let [rects (seq (:selection link-box))]
             [:div {:class "us-8b3060a4 us-2f32db7d" :style {"--selection-color" "var(--color-selection-focus)"}}
              (for [[i {:keys [left top width height]}] (map-indexed vector rects)]
                ^{:key i} [:span {:class "us-55767f28"
                                  :style {:height (px (- height 2)) :left (px left) :top (px (inc top)) :width (px width)}}])])
           (when-not comment? [doc-presence/others (:item-id object) interactive-ref])
           (when-not comment? [page-search-views/layer (:item-id object) interactive-ref])
           (when (and link-box (not comment?)) [link-menu vk (:item-id object) link-box close-link!])]
          ;; (The link menu takes the bar's place. Original: the contextbar hides while it is open.)
          (when-let [bar (when-not (or comment? link-box) @page-selection-bar)]
            [bar vk (:item-id object) #(some-> (.-current interactive-ref) .-parentElement)])
          (when-not comment? [slash-views/menu vk])
          (when-not comment? [doc-presence/sender (:item-id object)])
          (when-not comment? [a11y-views/region vk (:item-id object)])
          (when-not comment? [block-menu-views/menu vk])
          (when-not comment? [callout-views/menu vk])
          (when-not comment? [image-views/lightbox])
          [search-views/menu]
          (when-not comment? [search-views/hint])
          [display-as-views/menu]
          (when-not (or link-box comment?) [link-bubble-views/bubble open-link!])
          [:div {:class "contextbar-theme-pages"} [spell-menu/bar]]]])
    (let [r (editor-rect object)
          {:keys [x y]} (<sub ::viewport/board->viewport-rect vk r)
          scale (/ 1 (<sub ::viewport/zoom vk))
          {:keys [font-size padding align bold? line-height theme-name]} (editor/text-style object)
          lh (or line-height (layout/line-height font-size))
          eid (editor-dom-id object vk)
          theme (theme.model/resolve-theme (<sub :theme.state/theme (:file-id vk)))
          frame? (= :frame (object-type object))
          ;; A frame's name is edited in a box over its label. Original: the
          ;; :frame-label editor theme.
          ;; An unnamed frame's box is as wide as its placeholder. Original: the
          ;; label is measured with its placeholder while it is edited.
          {lx :x ly :y lw :width} (when frame?
                                    (cond-> (get-in object [:data :text-rect])
                                      (and (empty? (get-in object [:data :text])) (not (render/has-text? object)))
                                      (update :width max (js/Math.ceil (layout/measure (placeholder-text object) 13)))))
          [x y] (if frame? (let [p (<sub ::viewport/board->viewport-rect vk {:x lx :y ly :width 0 :height 0})] [(- (:x p) 2) (- (:y p) 2)]) [x y])
          theme-cls (theme-class (theme-variant object theme)
                                 (cond frame? "frame-label" theme-name theme-name :else (str "board-text" (name (text-state/font-size object))))
                                 "Dinsical")
          content-cls (str theme-cls "-content")
          layer-style {:font-size (px font-size) :font-family layout/font-family :font-style :normal
                      :font-weight (if bold? :bold :normal) :line-height (if frame? "16px" (px lh)) :text-align align}]
      [:<>
       [search-views/menu]
       [display-as-views/menu]
       [:div {:data-wc "fresh-editor"
              :on-key-down #(on-key-down vk object content-ref (.-current pending-caret) open-link! %)
              :on-mouse-down #(do (drop-outside-anchor! %) (reset! goal-x nil) (reset! (.-current pending-caret) nil))
              :class (css :position :absolute :top 0 :left 0 :cursor :text :transform-origin "0 0" :backface-visibility :hidden)
              :style {:transform (str "matrix3d(" scale ", 0, 0, 0, 0, " scale ", 0, 0, 0, 0, 1, 0, " x ", " y ", 0, 1)")}}
        [:div {:class (str theme-cls " contextbar-theme-dark " drop-zone-class " " (when link-box unfocused-class) "  us-44a0e978")
               :data-wc "editor-board"
               :id (str "editor-" eid)
               :style (cond-> (merge editor-board-style boards-theme-vars (syntax-vars theme (get-in object [:data :style :color])))
                        (not frame?) (merge (editor-text-vars object (<sub :theme.state.token/board-color-map vk)))
                        frame? (merge (let [c ((<sub :theme.state.token/board-color-map vk) "bg/silver")]
                                       ;; The label's color, as the canvas draws it in the mode in effect.
                                       {"--color-text" c "--color-placeholder" (red.color/with-alpha c 0.3)})))}
         ;; The theme's text rules. The canvas leaves the text of the object
         ;; being edited to the editor (its caret is the synthetic one).
         ;; (The theme's spelling colors: the underline of a misspelled word.)
         [:style (str "." content-cls "{color:var(--color-text)"
                      ";white-space:pre-wrap;overflow-wrap:break-word}"
                      ;; The selection is a translucent wash over the text, not the browser's.
                       (selection-rules theme-cls content-cls)
                       placeholder-rules
                       (board-text-rules content-cls font-size))]
         [:div {:class (cx interactive-class (css :position :relative :height "100%"))
                :data-wc "editor-interactive-content"}
          [:div {:class (cx interactive-dom-class (css :height "100%"))
                 :data-wc "editor-interactive-content-wrapper"
                 :id (str "interactive-" eid)
                 :ref #(set! (.-current interactive-ref) %)
                 :style (if frame?
                          {:line-height "16px" :font-style :normal :box-shadow "oklch(61% 0.148288 249) 0px 0px 0px 2px"
                           :text-align align :font-size (px font-size) :font-weight :normal
                           :background-color "var(--us-bg-base-4315fdef)" :width (px (+ lw 4))
                           :font-family layout/font-family :height "20px"}
                          {:line-height (px lh) :font-style :normal :text-align align :font-size (px font-size)
                           :font-weight :normal :width (px (:width r)) :font-family layout/font-family
                           :height (px (:height r))})}
           [:div {:class (css :height "100%")}
            [:div {:class (str content-class " " (css :outline-style :none :height "100%") " " content-cls)
                   :ref #(set! (.-current content-ref) %)
                   :content-editable true
                   :suppress-content-editable-warning true
                   :data-slate-editor true
                   :id (str "content-" eid)
                   :spell-check false
                   :style {:caret-color :transparent
                           :padding (str (px (:top padding)) " " (px (:right padding)) " " (px (:bottom padding)) " " (px (:left padding)))}}
             ;; Rebuilt after an IME composition, which edits the DOM itself.
             ^{:key ime-version} [:<> (blocks-view object eid font-size underlined)]]]
           [scale-ruler eid]
           [metrics content-cls (when (or frame? (#{:task :stack} (object-type object))) [:p])]
           ;; While the link menu has the focus, the selection shows instead of
           ;; the caret.
           [synthetic-cursor (when-not link-box cursor)]
           (when-let [rects (seq (:selection link-box))]
             [:div {:class "us-8b3060a4 us-2f32db7d" :style {:opacity 1}}
              (for [[i {:keys [left top width height]}] (map-indexed vector rects)]
                ^{:key i} [:span {:class "us-55767f28"
                                  :style {:height (px height) :left (px left) :top (px top) :width (px width)}}])])]]
         [:div {:class (str content-cls " us-e2682575 us-29a0b051 us-4f9e728c us-4275dd15 us-2f32db7d")   :style layer-style}]]]
       [:div {:class (str "utility-" eid " contextbar-theme-dark us-29a0b051") :style {:top (str y "px") :left (str x "px")}}
        (when link-box [link-menu vk (:item-id object) link-box close-link!])]
       [:div {:class "contextbar-theme-dark"} [spell-menu/bar]]]))))

(defn page-snapshot
  "A doc as it was (the time machine's view): its blocks as the page shows
  them, which can't be edited, with the blocks in `changed-ids` (what the
  selected change altered) marked. Original: the history editor
  (page.history.state/editor-content) with its highlight ranges."
  [item changed-ids]
  (let [object (assoc-in item [:data :object-type] :page)
        theme-cls "theme-pages-pages-light"
        content-cls (str theme-cls "-content")
        eid (str "page-history-" (:item-id object))
        metrics (<sub :page.text-options.state/metrics)]
    [:div {:data-wc "editor-page-history"
           :class (str theme-cls " contextbar-theme-pages us-44a0e978")
           :style (merge editor-board-style pages-theme-vars (page-vars metrics))}
     [:style (str (page-rules theme-cls content-cls) (page-layout-rules content-cls))]
     (when (seq changed-ids)
       [:style (str (apply str (interpose "," (for [id changed-ids] (str "." content-cls " [data-block-id=\"" id "\"]"))))
                    "{background:oklch(80% 0.1551 89 / 25%);border-radius:3px}")])
     [:div {:class (str content-class " " content-cls)
            :data-wc "editor-page-history-content"
            :style {:line-height "var(--page-lh)" :font-size "var(--page-fs)" :font-family layout/font-family
                    :padding "76px 65px" :min-height "calc(100vh - 100px)" :caret-color :transparent
                    :user-select :text}}
      (blocks-view object eid (:font-size metrics) {})]]))

(defn page-editor
  "The editor of a doc page `item` (an item of type :page), in the page's
  own viewport key (`vk` with :page?)."
  [vk item & [extra]]
  ^{:key (str (:item-id item))} [:f> editor* vk (assoc-in item [:data :object-type] :page) extra])

(defn comment-editor-view
  "The editor of the comment draft `draft` (see editor.core.views.input/draft),
  in a viewport key of `vk` with :draft-id."
  [vk draft]
  ^{:key (str (:item-id draft))} [:f> editor* (assoc vk :draft-id (:item-id draft)) draft])

(defn editor
  "The editor of the object being edited in viewport `vk`, if any."
  [vk]
  (when-let [id (<sub :board.input.state/input-object-id)]
    (when (<sub :board.input.state/is-input-object-id? id vk)
      (when-let [object (<sub :items.state/item id)]
        (when-not (:deleted object)
          ^{:key (str id)} [:f> editor* vk (input/editable object)])))))

(defn- readonly*
  [comment-id children]
  (let [ref (react/use-ref nil)]
    ;; A saved comment's text is shown by a read-only editor, which measures
    ;; itself when it is shown. Original: the read-only editor's mount
    ;; (update-dims, then on-first-measure).
    (react/use-effect
     (fn []
       (let [el (.-current ref)
             r (some-> el .getBoundingClientRect)]
         (flow/dispatch :editor.core.state.dimensions/update-dims comment-id
                        (assoc (measure-blocks el)
                               :editor-rect (when r {:x (.-x r) :y (.-y r) :width (.-width r) :height (.-height r)})))
         (flow/dispatch :editor.plugin.hooks/on-first-measure comment-id)
         #(swap! flow/app-db update :editor.core.state.dimensions/dims dissoc comment-id)))
     #js [(str comment-id)])
    (into [:div {:data-wc "readonly-container" :style {:cursor "text"} :ref ref}] children)))

(defn readonly-container
  "The read-only editor of the comment `comment-id`, showing `children` (its
  blocks)."
  [comment-id & children]
  [:f> readonly* comment-id children])
