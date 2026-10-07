(ns board.editor.state
  "The text editor of the object being edited (board.input.state): set up
  when the editor mounts, finished when it unmounts. Original:
  board.editor.state (initialize, teardown).
  The editor keeps its text in the object; its selection is in the db as positions in
  the text (editor.core.views.input/selection: [block-id offset] anchor and focus),
  written as the DOM's selection moves, and placed in the DOM from ::input/caret when
  an edit sets it. Its marks to type with and its undo history are in
  editor.core.views.input.
  A doc is stored as the original stores it (a :block item under the file for
  each block, its text a node for each character: page.model, page.state); the
  editor takes it as the object's content, which page.state makes of those
  items and writes back into them.
  The selection waiting to be placed in the DOM after an edit is in the db too
  (editor.core.views.input/pending, per editor).
  TODO(port): the original's own editor state (editor.core.*) works on the
  nodes themselves and the DOM's selection is derived from the model's. Here the editor
  works on the content made of the nodes, and the DOM's selection is what the user moves
  (the model's follows it). Blocker: a board object's text is stored as hiccup :content in
  the original too, not as nodes, so one model must serve both; and every edit (insert,
  delete, marks, links, mentions, paste, undo, spelling) reads and writes :content in about
  50 files (page.model and editor.core.model.nodes are the only converters), so moving it
  onto nodes is a rewrite of the edit operations that cannot be done in steps without
  breaking the doc and board text scenarios together."
  (:require [board.object.model :as model]
            [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.selection.state]
            [board.text.layout :as layout]
            [board.undo.state :as undo]
            [common.reactions.state.emoji]
            [board.object.render :as render]
            [board.placeholder.state :as placeholder]
            [editor.core.views.input :as input]
            [editor.link.plugin.insert-link.state :as insert-link]
            [board.editor.plugin :as board-plugin]
            [board.editor.plugins :as plugins-ns]
            [editor.emoji.model :as emoji-plugin]
            [editor.keyboard.plugin :as keyboard-plugin]
            [editor.plugin.hooks :as hooks]
            [editor.ref.plugins.search-menu.model :as search-menu]
            [editor.slash.state :as slash]
            [editor.selection.plugin.contextbar.formatting.model :as formatting]
            [editor.spelling.hover-menu.state :as hover-menu]
            [editor.smart-delimiters.plugin :as smart-delimiters]
            [editor.spelling.model :as spelling-model]
            [editor.spelling.state :as spelling]
            [items.state :as items]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::editing (fn [root _] root) [::root])

(flow/reg-sub ::board-contextbar?
              ;; Whether the open text editor is one of a board's objects, whose bar the board draws
              ;; (the board-contextbar flag of the editor's config, iWc).
              (fn [root _] (some? root)) [::root])

(flow/reg-sub ::object-type
              (fn [items id _vk] (some-> (get items id) (get-in [:data :object-type])))
              (fn [_id vk] [:items.state/parent-children (:file-id vk)]))

(defmulti plugins
  "Which editor plugins an object type gets: :full (KU: with the emoji
  plugin, which asks for the emojis as it's made, and the keyboard plugin,
  which clears the focus on escape) or :basic. Original: plugins (NU).
  The plugins themselves are in plugin-list."
  identity)
(defmethod plugins :default [_] :basic)
(doseq [t [:simple-note :connector :shape :attachment :w-annotation :text :icon :mindmap :stack :sd-actor :image
           :w-button :w-group :w-tabs :w-tag :w-icon :w-tooltip
           ;; A doc's editor and a comment's have the full plugins too.
           :page :comment]]
  (defmethod plugins t [_] :full))

(defn full-plugins? [object-type] (= :full (plugins object-type)))

(def ^:private all-marks
  "The marks of the original's full set of inline tags (VD): bold, italic,
  strikethrough, code, highlight and links (it adds emojis, mentions and the
  soft return, which aren't marks)."
  #{:b :i :s :code :highlight :a})

(defmulti supported-inline-tags
  "The marks the text of an object type supports (none for a type not listed).
  Original: board.editor.context/supported-inline-tags (MU)."
  identity)
(defmethod supported-inline-tags :default [_] #{})
(doseq [t [:connector :link :simple-note :shape :text :w-annotation :sd-actor :attachment :icon :mindmap :image
           :w-icon :w-tooltip :w-button :w-dropdown :w-group :w-input :w-slider :w-tabs :w-tag :page]]
  (defmethod supported-inline-tags t [_] all-marks))
;; A stack's text has no bold or links.
(defmethod supported-inline-tags :stack [_] #{:highlight :s :code :i})

(def ^:private text-block-tags #{:ul :ol :checklist :h1 :h2 :h3 :p})

(defmulti supported-block-tags
  "The block tags the text of an object type supports (none for a type not
  listed). Original: board.editor.context/supported-block-tags (JU)."
  identity)
(defmethod supported-block-tags :default [_] #{})
(doseq [t [:connector :attachment :w-annotation :icon :mindmap :sd-actor :image :w-icon :w-tooltip]]
  (defmethod supported-block-tags t [_] text-block-tags))
(doseq [t [:simple-note :shape :text]]
  (defmethod supported-block-tags t [_] (conj text-block-tags :code-block)))
(defmethod supported-block-tags :code [_] #{:code-block})
;; A doc has all of its blocks: the page editor's config lists every tag.
(defmethod supported-block-tags :page [_]
  #{:ul :ol :checklist :h1 :h2 :h3 :p :code-block :title :togglelist :divider :quote :callout})

(defmulti text-style
  "Font and padding of an object's text box: the editor config's text style
  (editor-context-args). Original: the text style of the editor's config."
  (fn [object] (get-in object [:data :object-type])))

(defmethod text-style :default [_] {:font-size 18 :padding {:top 0 :right 0 :bottom 0 :left 0} :align :left})

(defmethod text-style :comment [_]
  {:font-size 16 :line-height "22px" :padding {:top 7 :right 10 :bottom 7 :left 10} :align :left})

(defmethod text-style :page [_]
  ;; A doc page's text: 18px, padded 76px 65px in the page.
  {:font-size 18 :padding {:top 76 :right 65 :bottom 76 :left 65} :align :left})

(defmethod text-style :simple-note [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {tx :x ty :y text-h :height :or {text-h 36}} (get-in object [:data :text-rect])
        pad (if tx (- tx x) 15)]
    {:font-size (get render/sticky-font-sizes (get-in object [:data :style :font-size] :l1) 27)
     :align :left :padding {:top (if ty (- ty y) pad) :right pad :left pad
                                          :bottom (- height (if ty (- ty y) pad) text-h)}}))

(defmethod text-style :frame [_] {:font-size 13 :align :left :padding {:top 2 :right 2 :bottom 2 :left 2}})

(defmethod text-style :mindmap [object]
  (let [{:keys [height]} (get-in object [:data :rect])]
    {:font-size 27 :align :left :padding {:top 18 :right 20 :left 20 :bottom (- height 18 36)}}))

(defmethod text-style :shape [object]
  (let [{:keys [y height]} (get-in object [:data :rect])
        {ty :y th :height} (get-in object [:data :text-rect])]
    {:font-size 18 :align (get-in object [:data :style :text-align] :center)
     :padding {:top (- ty y) :right 8 :left 8 :bottom (- (+ y height) ty th)}}))

(defmethod text-style :connector [_]
  ;; The label's padding (O6b).
  {:font-size 18 :align :center :padding {:top 2 :right 4 :bottom 2 :left 4}})

(defn plugin-list
  "The plugins an editor of `object-type` starts with, in the order their
  hooks run: the object type's own, the board editor's (shortcuts), the
  spelling plugin and its hover menu, the smart delimiters and the
  formatting context bar. Original: t0d (with KU/x0d adding those of the
  full editor).
  The boards plugin's display content hook is covered by the object being
  rendered on every save, the transparent plugin is left out (the editor
  shows its text), the markdown shortcuts are those of editor.core.views.input,
  the syntax highlighting is board.text.syntax with the language menu of the
  bar, and the link menu is the insert-link state.
  The search menu plugin (mentions of people, teams, files and items, as
  chips) is editor.ref.plugins.search-menu.
  The display-as menu of a mention of an item (Workspace link, Link, Title) is
  editor.ref.plugins.display-as-menu.
  Its Embed option shows the item as a nest frame (editor.embed.views, editor.nest.views)."
  [object-type]
  (filterv some?
           [slash/plugin
            (when (full-plugins? object-type) search-menu/plugin)
            (plugins-ns/make-object-type-plugin object-type)
            board-plugin/plugin
            spelling-model/plugin
            hover-menu/plugin
            smart-delimiters/plugin
            formatting/plugin
            ;; The full editor's: the keyboard shortcuts and the emoji shortcodes.
            (when (full-plugins? object-type) keyboard-plugin/plugin)
            (when (full-plugins? object-type) emoji-plugin/plugin)]))

(defn soft-returns?
  "Whether shift-Enter breaks the line inside a block (a soft return) or,
  for objects whose text has no soft returns, starts a new block.
  Original: the :inline-tags of the object types' editor config (MU, the
  connector's pO) without :soft-return."
  [object-type]
  (not (#{:connector :attachment :icon :mindmap :image :w-dropdown :w-group} object-type)))

(defn editor-config
  "What the editor of an object type is configured with: the block tags and
  the marks its text supports, whether a soft return breaks a line, and its
  plugins' kind. Original: the editor's config (pO)."
  [object-type]
  {:block-tags (supported-block-tags object-type)
   :inline-tags (supported-inline-tags object-type)
   :soft-returns? (soft-returns? object-type)
   :plugins (plugins object-type)})

(flow/reg-sub ::editor-context
              ;; Building the context builds its plugins; the subscription is rebuilt
              ;; only when it's subscribed afresh or the object's type changes, while
              ;; event handlers (undo checkpoints) build it anew each time.
              ;; The context: its item, viewport and plugins, and the editor's config
              ;; (pO, editor-context-args): the tags its text supports. Its text style
              ;; is text-style, which depends on the object.
              (fn [object-type id vk]
                (when (and object-type (or (model/supports-text? {:data {:object-type object-type}})
                                         ;; A table's cell is edited as the table.
                                         (= :fresh-table object-type)))
                  (when (full-plugins? object-type)
                    (flow/dispatch :common.reactions.state.emoji/load-emojis))
                  {:item-id id :viewport-key vk :plugins (plugin-list object-type)
                   :config (editor-config object-type)}))
              (fn [id vk] [::object-type id vk]))

(defn- build-selected-context
  "Builds the single selected object's editor context as changes are
  committed. Original: hdd in qR."
  [db vk]
  (when-let [id (when vk (flow/sub db :board.selection.state/single-selected-object-id vk))]
    (flow/sub db ::editor-context id vk)))

(swap! undo/commit-hooks assoc ::editor-context build-selected-context)

;; A board change made while a text editor is open is a history entry of the
;; editor's own, so its undo goes on to undo the change. Original: qR's ERm.
(reset! input/board-undo-fn (fn [db redo?] (undo/undo db :redo? redo? :input-undo? true)))
(swap! undo/checkpoint-hooks assoc ::editor-checkpoint
       (fn [db _board-id redo?]
         (if-let [id (when-not redo? (get-in db [::root :object-id]))]
           (input/reg-board-checkpoint db id)
           db)))

(defmulti prepare-for-editing
  "The object as the editor starts on it: one that keeps its text elsewhere
  (a card, on its task item) gets it as content to edit."
  (fn [object] (get-in object [:data :object-type])))
(defmethod prepare-for-editing :default [object] object)

(defn initialize
  "Original: initialize."
  [db {:keys [item-id viewport-key]}]
  (hooks/install item-id (plugin-list (cond (:page? viewport-key) :page
                                            (:draft-id viewport-key) :comment
                                            :else (get-in db [:items (:file-id viewport-key) :woc :items item-id :data :object-type]))))
  (let [path [:items (:file-id viewport-key) :woc :items item-id]
        object (get-in db path)
        prepared (when object (prepare-for-editing object))
        db (if (and prepared (not= prepared object)) (assoc-in db path prepared) db)]
    (-> (assoc db ::root {:object-id item-id :viewport-key viewport-key :text-before nil})
        (spelling/open item-id))))

(flow/reg-event ::initialize initialize)

(defn- empty-text? [object]
  (every? (comp empty? layout/block-text val) (get-in object [:data :content])))

(defmulti delete-when-empty?
  "Whether an object left without text is removed when editing ends."
  (fn [object] (get-in object [:data :object-type])))
(defmethod delete-when-empty? :default [_] false)
(defmethod delete-when-empty? :text [_] true)

(defmulti on-finish-editing
  "The object as editing ends."
  (fn [object] (get-in object [:data :object-type])))
(defmethod on-finish-editing :default [object] object)
;; An unnamed section keeps no label content.
(defmethod on-finish-editing :frame [object]
  (if (empty-text? object) (update object :data dissoc :content) object))

;; Runs once editing of an object ends and it is saved (a card copies its
;; title to its task item).
(defmulti after-finish-editing
  (fn [_db object] (get-in object [:data :object-type])))
(defmethod after-finish-editing :default [db _] db)

(defn teardown
  "Finishes editing: an empty text object goes away, and the edit becomes an
  undo checkpoint. Original: teardown."
  [db {:keys [item-id viewport-key]}]
  (hooks/uninstall item-id)
  (let [object (get-in db [:items (:file-id viewport-key) :woc :items item-id])
        db (-> (dissoc db ::root) (input/clear-history item-id) (insert-link/teardown item-id) (spelling/teardown item-id))]
    (cond
      (or (nil? object) (:deleted object)) db
      (and (delete-when-empty? object) (empty-text? object)) (del/delete-object db object)
      :else (let [finished (on-finish-editing object)
                  db (if (= finished object) db (upd/update-object db finished))
                  db (after-finish-editing db finished)]
              (undo/reg-checkpoint db :operation :undo/edit-text)))))

(flow/reg-event ::teardown teardown)

(defn update-content-via-editor
  "Applies (f content & args) to the content blocks of object `item-id` and
  saves it re-rendered. Original: oRm (update-object-f with pGb)."
  [db item-id f & args]
  (if-let [object (items/get-item db item-id)]
    (let [object (apply update-in object [:data :content] f args)]
      (upd/update-object db (render/render-object object (placeholder/render-context db (:parent-id object)))))
    (do (js/console.error "update-object-f: object with id" item-id "not found")
        db)))

(flow/reg-event ::update-content-via-editor update-content-via-editor)
