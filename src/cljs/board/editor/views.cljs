(ns board.editor.views
  "The text editor over the object being edited: a contenteditable laid over
  the object's text, in the object layer of the viewport. Typing goes through
  the editor input events (editor.core.views.input), which save the object;
  the canvas draws the text, so the editor's own text is transparent and only
  its caret shows. Original: the fresh editor (VQg, main.js:310348) and the
  editor view ($W.lkg).
  TODO(port): the original editor's DOM (block metrics, synthetic cursor,
  the scale ruler), rich text, the editor keyboard mode."
  (:require [board.editor.state :as editor]
            [board.input.state]
            [board.mindmap.state]
            [board.text.layout :as layout]
            [board.text.state :as text-state]
            [board.viewport.state :as viewport]
            [editor.core.state.dimensions]
            [editor.core.state.focus]
            [editor.core.state.input]
            [editor.core.state.hover]
            [editor.plugin.hooks]
            [editor.selection.dom]
            [editor.spelling.state]
            [editor.core.views.input :as input]
            [editor.selection.state]
            [items.state]
            [theme.model]
            [theme.state]
            [red.react :as react]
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
  (into {} (for [k [:ul :ol :checklist :h1 :h2 :h3 :code-block]] [k (str (gensym (name k)))])))

(defn- object-type [object] (get-in object [:data :object-type]))

(defmulti text-style
  "Font and padding of an object's text box."
  object-type)

(defmethod text-style :default [_] {:font-size 18 :padding {:top 0 :right 0 :bottom 0 :left 0} :align :left})

(defmethod text-style :simple-note [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {tx :x ty :y text-h :height :or {text-h 36}} (get-in object [:data :text-rect])
        pad (if tx (- tx x) 15)]
    {:font-size 27 :align :left :padding {:top (if ty (- ty y) pad) :right pad :left pad
                                          :bottom (- height (if ty (- ty y) pad) text-h)}}))

(defmethod text-style :frame [_] {:font-size 13 :align :left :padding {:top 2 :right 2 :bottom 2 :left 2}})

(defmethod text-style :mindmap [object]
  (let [{:keys [height]} (get-in object [:data :rect])]
    {:font-size 27 :align :left :padding {:top 18 :right 20 :left 20 :bottom (- height 18 36)}}))

(defmethod text-style :shape [object]
  (let [{:keys [y height]} (get-in object [:data :rect])
        {ty :y th :height} (get-in object [:data :text-rect])]
    {:font-size 18 :align :center :padding {:top (- ty y) :right 8 :left 8 :bottom (- (+ y height) ty th)}}))

(defmethod text-style :connector [_]
  ;; The label's padding (O6b).
  {:font-size 18 :align :center :padding {:top 2 :right 4 :bottom 2 :left 4}})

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

(defn- caret-position
  "[block-id offset] of the DOM caret inside `content`."
  [^js content]
  (let [sel (js/window.getSelection)]
    (when (and sel (pos? (.-rangeCount sel)))
      (let [node (.-anchorNode sel)
            el (if (= 3 (.-nodeType node)) (.-parentElement node) node)
            block (some-> el (.closest "[data-block-id]"))]
        (when (and block (.contains content block))
          (let [range (js/document.createRange)]
            (.selectNodeContents range block)
            (.setEnd range node (.-anchorOffset sel))
            [(uuid (.getAttribute block "data-block-id")) (count (.toString range))]))))))

(defn- place-caret!
  "Puts the DOM caret at `offset` in block `block-id`."
  [^js content [block-id offset]]
  (when-let [block (.querySelector content (str "[data-block-id=\"" block-id "\"]"))]
    (let [walker (js/document.createTreeWalker block js/NodeFilter.SHOW_TEXT)
          sel (js/window.getSelection)
          range (js/document.createRange)]
      (loop [remaining offset]
        (if-let [node (.nextNode walker)]
          (let [len (.-length (.-data node))]
            (if (<= remaining len)
              (do (.setStart range node remaining) (.collapse range true))
              (recur (- remaining len))))
          (do (.selectNodeContents range block) (.collapse range false))))
      (.removeAllRanges sel)
      (.addRange sel range))))

(defn- last-position [object]
  (when-let [[id block] (last (sort-by (comp str :idx val) (get-in object [:data :content])))]
    [id (count (layout/block-text block))]))

(defn- caret-rect
  "The board rect of the edited text (scrolled into view while typing)."
  [object]
  (get-in object [:data :text-rect]))

(defn- object-rect [vk object-id]
  (get-in @flow/app-db [:items (:file-id vk) :woc :items object-id :data :rect]))

(defn- remeasure!
  "The editor re-measures after the edit when it resized the
  object. A text object's editor is as wide as its text (trailing spaces
  too), so every edit resizes it."
  [vk object-id rect-before]
  (let [r (object-rect vk object-id)
        object (get-in @flow/app-db [:items (:file-id vk) :woc :items object-id])]
    ;; (A frame's label grows with its name.)
    (when (or (not= r rect-before) (#{:text :frame} (object-type object)))
      (flow/dispatch :editor.core.state.dimensions/update-dims object-id {:editor-rect r}))))

(defn- first-position [object]
  (when-let [[id _] (first (sort-by (comp str :idx val) (get-in object [:data :content])))]
    [id 0]))

(defn- on-before-input [vk object-id content-ref pending-caret ^js e]
  (let [rect-before (object-rect vk object-id)
        content (.-current content-ref)
        ;; A selection (all of the text, as Enter selects it) is replaced.
        ranged? (and (nil? @pending-caret) (not (.-isCollapsed (js/window.getSelection))))
        ;; Until the last edit is rendered, the DOM caret lags behind it.
        [block-id offset :as pos] (cond @pending-caret @pending-caret
                                        ranged? (first-position (input/editable (get-in @flow/app-db [:items (:file-id vk) :woc :items object-id])))
                                        :else (caret-position content))
        input-type (.-inputType e)]
    (.preventDefault e)
    (when pos
      (case input-type
        "insertText"
        (let [text (.-data e)]
          (flow/dispatch-sync :editor.core.state.hover/set-hover-block-id block-id)
          (flow/dispatch-sync ::input/insert-replacement-text! vk object-id block-id offset text :replace-rest? ranged?)
          (reset! pending-caret [block-id (+ offset (count text))])
          (flow/dispatch :editor.selection.state/scroll-to-cursor vk
                         (caret-rect (get-in @flow/app-db [:items (:file-id vk) :woc :items object-id])))
          (remeasure! vk object-id rect-before))

        "deleteContentBackward"
        (let [o (input/editable (get-in @flow/app-db [:items (:file-id vk) :woc :items object-id]))
              blocks (vec (sort-by (comp str :idx val) (get-in o [:data :content])))
              i (first (keep-indexed (fn [i [id _]] (when (= id block-id) i)) blocks))]
          (flow/dispatch-sync ::input/delete-backward! vk object-id block-id offset)
          (remeasure! vk object-id rect-before)
          (reset! pending-caret (cond
                                  (pos? offset) [block-id (dec offset)]
                                  (and i (pos? i)) (let [[prev-id prev] (nth blocks (dec i))]
                                                     [prev-id (count (layout/block-text prev))])
                                  :else pos)))

        ("insertParagraph" "insertLineBreak")
        (let [new-id (random-uuid)]
          (flow/dispatch-sync :editor.core.state.input/insert-new-line-at-focus vk object-id block-id offset new-id)
          (reset! pending-caret [new-id 0]))

        nil))))

(defn- on-key-down [vk object ^js e]
  (if (= "Escape" (.-key e))
    (do (flow/dispatch :editor.core.state.hover/set-hover-block-id nil)
        (when (editor/full-plugins? (object-type object))
          (flow/dispatch :editor.core.state.focus/clear-focus)))
    (do
      ;; Tab stays in the editor (the original's editor takes it); on a mind
      ;; map node, Tab adds a child and defmod-enter a sibling above.
      ;; TODO(port): list indenting.
      (when (= "Tab" (.-key e)) (.preventDefault e))
      (when (= :mindmap (object-type object))
        (cond
            (and (= "Tab" (.-key e)) (not (.-shiftKey e)))
            (flow/dispatch :board.mindmap.state/add-child-node vk (:item-id object))
            (and (= "Tab" (.-key e)) (.-shiftKey e))
            (flow/dispatch :board.mindmap.state/select-parent vk (:item-id object))
            (and (= "Enter" (.-key e)) (or (.-metaKey e) (.-ctrlKey e)))
            (do (.preventDefault e)
                (flow/dispatch :board.mindmap.state/add-sibling vk (:item-id object) :before)
                ;; The editor still takes the Enter (Qad), once the input has moved on.
                (flow/dispatch :editor.core.state.input/insert-new-line-at-focus vk (:item-id object)))
            ;; Enter adds a sibling below, alt-enter a parent; shift-enter
            ;; breaks the line. Original: the mind map editor's enter binding.
            (and (= "Enter" (.-key e)) (.-altKey e))
            (do (.preventDefault e)
                (flow/dispatch :board.mindmap.state/add-parent-node vk (:item-id object)))
            (and (= "Enter" (.-key e)) (not (.-shiftKey e)))
            (do (.preventDefault e)
                (flow/dispatch :board.mindmap.state/add-sibling vk (:item-id object) :after))))
      ;; Keys belong to the editor, not the board's shortcuts.
      (.stopPropagation e))))

(defn- editor-dom-id
  "Original: JD (the editor's id within its viewport)."
  [object vk]
  (str "board-" (:item-id object) "-" (:viewport-id vk)))

(defn- blocks-view
  "The paragraphs: text in a node span, an empty one as the placeholder.
  Original: the block and node renderers (pig/kig placeholder, main.js:485861)."
  [object eid]
  (for [[id block] (sort-by (comp str :idx val) (get-in object [:data :content]))
        :let [text (layout/block-text block)
              nidx (js/encodeURIComponent (str (:idx block)))]]
    ^{:key (str id)}
    [:p {:class (cx block-class p-class) :data-block-id (str id) :id (str "block-" eid "-" id) :style {:padding-left 0}}
     (if (empty? text)
       ;; TODO(port): the placeholder text per object type and the text after it.
       ^{:key "placeholder"}
       [:span {:class (str placeholder-class " node-" eid " " ph-cursor-start-class " us-9cf0b126 us-a7164f45")
               :data-nidx nidx
               :style {"--placeholder-content" "\"Add text\""}}
        "\u2060"
        [:span {:class "us-6065b53b us-e2682575 us-a0802395"}]]
       ^{:key "text"} [:span {:class (str "node-" eid) :data-nidx nidx} text])]))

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

(def ^:private editor-board-style
  "The editor's CSS variables (the boards themes share these values)."
  {"--color-code-line-number" "oklch(0% 0 248 / 30%)" "--color-code-border" "oklch(0% 0 248 / 10%)"
   "--color-text" "oklch(33% 0.03 248)" "--color-code-line-divider" "oklch(0% 0 248 / 10%)"
   "--color-code-bg" "oklch(90% 0.01 248 / 50%)" :cursor :text "--ideal-text-width" "100%"
   "--color-placeholder" "rgba(41,55,68,0.3)" "--color-code-block-bg" "oklch(90% 0.01 248 / 50%)"
   "--white-space-placeholder" :nowrap})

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
  interactive box), for a font of `font-size`."
  [^js base font-size]
  (let [sel (js/window.getSelection)]
    (when (and base sel (pos? (.-rangeCount sel)))
      (let [range (.getRangeAt sel 0)
            r (let [rects (.getClientRects range)] (if (pos? (.-length rects)) (aget rects 0) (.getBoundingClientRect range)))
            b (.getBoundingClientRect base)
            ratio (if (pos? (.-width b)) (/ (.-offsetWidth base) (.-width b)) 1)]
        (when (and r (pos? (.-height r)))
          {:left (/ (js/Math.round (* 100 (- (* ratio (- (.-left r) (.-left b))) 1))) 100)
           :top (js/Math.floor (+ (* ratio (- (.-top r) (.-top b))) (/ (- (* ratio (.-height r)) font-size) 2)))
           :height font-size})))))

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

(defn- editor*
  "Original: VQg."
  [vk object]
  (let [props {:item-id (:item-id object) :viewport-key vk}
        editor-id (:item-id object)
        content-ref (react/use-ref nil)
        pending-caret (react/use-ref (atom nil))
        mounted (react/use-ref false)
        interactive-ref (react/use-ref nil)
        [cursor set-cursor!] (react/use-state nil)
        font-size (:font-size (text-style object))]
    (when-not (.-current mounted)
      ;; (Text objects and mind map nodes check after marking even then.)
      (set! (.-current mounted) (if (or @opened? (not (checks-first? object))) true :first))
      (reset! opened? true))
    (<sub ::editor/editor-context editor-id vk)
    (react/use-effect
     (fn []
       (flow/dispatch-sync ::editor/initialize props)
       (let [el (.-current content-ref)
             remark-frame (atom nil)]
         ;; The original editor's mount sequence: measure, focus, spellcheck.
         (flow/dispatch :editor.selection.state/set-first-click-has-happened editor-id false)
         (flow/dispatch :editor.core.state.dimensions/update-dims editor-id
                        {:editor-rect (some-> el .getBoundingClientRect (as-> r {:x (.-x r) :y (.-y r) :width (.-width r)
                                                                                 :height (.-height r)}))})
         (flow/dispatch :editor.plugin.hooks/on-first-measure editor-id)
         (when el
           (.focus el)
           (if (= :all (flow/sub @flow/app-db :board.input.state/autoselect))
             (doto (js/window.getSelection) (.selectAllChildren el))
             (when-let [pos (last-position object)] (place-caret! el pos)))
           (flow/dispatch :editor.core.state.focus/request-focus editor-id)
           (if (= :first (.-current mounted))
             (do (flow/dispatch :editor.spelling.state/spellcheck-dirty-blocks editor-id)
                 (flow/dispatch :editor.spelling.state/mark-all-blocks-dirty editor-id))
             (do (flow/dispatch :editor.spelling.state/mark-all-blocks-dirty editor-id)
                 (flow/dispatch :editor.spelling.state/spellcheck-dirty-blocks editor-id)))
           (flow/dispatch :editor.core.state.focus/set-dom-focus editor-id true)
           (flow/dispatch :editor.selection.dom/sync-selection! editor-id)
           (flow/dispatch :editor.core.state.focus/set-focus-dom-input-on-update editor-id false)
           ;; Once the editor has rendered again (after the context bar measures),
           ;; its blocks are checked again (and, in the page's first editor, marked
           ;; again first). In the original this is the spellcheck sub (G_d)
           ;; re-running before the plugin's dictionary version catches up.
           (reset! remark-frame
                   (js/requestAnimationFrame
                    (fn []
                      (when (= :first (.-current mounted))
                        (flow/dispatch :editor.spelling.state/mark-all-blocks-dirty editor-id))
                      (flow/dispatch :editor.spelling.state/spellcheck-dirty-blocks editor-id)))))
         (fn []
           (some-> @remark-frame js/cancelAnimationFrame)
           ;; The spelling plugin's pending check goes with the editor.
           (flow/cancel-debounced! :editor.spelling.state/spellcheck-dirty-blocks)
           (flow/dispatch-sync ::editor/teardown props))))
     #js [(str (:item-id object))])
    ;; The synthetic caret follows the DOM selection.
    (react/use-effect
     (fn []
       (let [update! #(let [c (dom-caret-rect (.-current interactive-ref) font-size)]
                        (set-cursor! (fn [old] (if (= old c) old c))))]
         (update!)
         (js/document.addEventListener "selectionchange" update!)
         #(js/document.removeEventListener "selectionchange" update!)))
     #js [(str (:item-id object)) font-size])
    ;; Native beforeinput: React's onBeforeInput carries no inputType.
    (react/use-effect
     (fn []
       (when-let [el (.-current content-ref)]
         (let [h #(on-before-input vk (:item-id object) content-ref (.-current pending-caret) %)]
           (.addEventListener el "beforeinput" h)
           #(.removeEventListener el "beforeinput" h))))
     #js [(str (:item-id object))])
    (react/use-layout-effect
     (fn []
       (when-let [pos @(.-current pending-caret)]
         (reset! (.-current pending-caret) nil)
         (some-> (.-current content-ref) (place-caret! pos)))
       js/undefined)
     ;; After every render.
     js/undefined)
    (let [r (editor-rect object)
          {:keys [x y]} (<sub ::viewport/board->viewport-rect vk r)
          scale (/ 1 (<sub ::viewport/zoom vk))
          {:keys [font-size padding align]} (text-style object)
          lh (layout/line-height font-size)
          eid (editor-dom-id object vk)
          theme (theme.model/resolve-theme (<sub :theme.state/theme (:file-id vk)))
          frame? (= :frame (object-type object))
          ;; A frame's name is edited in a box over its label. Original: the
          ;; :frame-label editor theme.
          {lx :x ly :y lw :width} (when frame? (get-in object [:data :text-rect]))
          [x y] (if frame? (let [p (<sub ::viewport/board->viewport-rect vk {:x lx :y ly :width 0 :height 0})] [(- (:x p) 2) (- (:y p) 2)]) [x y])
          theme-cls (theme-class (theme-variant object theme)
                                 (if frame? "frame-label" (str "board-text" (name (text-state/font-size object))))
                                 "Dinsical")
          content-cls (str theme-cls "-content")
          layer-style {:font-size (px font-size) :font-family layout/font-family :font-style :normal
                      :font-weight :normal :line-height (if frame? "16px" (px lh)) :text-align align}]
      [:<>
       [:div {:data-wc "fresh-editor"
              :on-key-down (partial on-key-down vk object)
              :class (css :position :absolute :top 0 :left 0 :cursor :text :transform-origin "0 0" :backface-visibility :hidden)
              :style {:transform (str "matrix3d(" scale ", 0, 0, 0, 0, " scale ", 0, 0, 0, 0, 1, 0, " x ", " y ", 0, 1)")}}
        [:div {:class (str theme-cls " contextbar-theme-dark " drop-zone-class "   us-44a0e978")
               :data-wc "editor-board"
               :id (str "editor-" eid)
               :style (cond-> editor-board-style
                        frame? (assoc "--color-text" "oklch(62% 0.03 248)" "--color-placeholder" "rgba(121,136,151,0.3)"))}
         ;; The theme's text rules. The canvas draws the text, so the DOM text
         ;; is transparent and the caret is the synthetic one.
         ;; (A frame's label isn't drawn while it is edited, so its text shows.)
         [:style (str "." content-cls "{color:" (if frame? "var(--color-text)" "transparent")
                      ";white-space:pre-wrap;overflow-wrap:break-word}")]
         [:div {:class (cx interactive-class (css :position :relative :height "100%"))
                :data-wc "editor-interactive-content"}
          [:div {:class (cx interactive-dom-class (css :height "100%"))
                 :data-wc "editor-interactive-content-wrapper"
                 :id (str "interactive-" eid)
                 :ref #(set! (.-current interactive-ref) %)
                 :style (if frame?
                          {:line-height "16px" :font-style :normal :box-shadow "oklch(0.61 0.15 249) 0px 0px 0px 2px"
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
             (blocks-view object eid)]]
           [scale-ruler eid]
           [metrics content-cls (when frame? [:p])]
           [synthetic-cursor cursor]]]
         [:div {:class (str content-cls " us-e2682575 us-29a0b051 us-4f9e728c us-4275dd15 us-2f32db7d")   :style layer-style}]]]
       [:div {:class (str "utility-" eid " contextbar-theme-dark us-29a0b051") :style {:top (str y "px") :left (str x "px")}}]])))

(defn editor
  "The editor of the object being edited in viewport `vk`, if any."
  [vk]
  (when-let [id (<sub :board.input.state/input-object-id)]
    (when (<sub :board.input.state/is-input-object-id? id vk)
      (when-let [object (<sub :items.state/item id)]
        (when-not (:deleted object)
          ^{:key (str id)} [:f> editor* vk (input/editable object)])))))
