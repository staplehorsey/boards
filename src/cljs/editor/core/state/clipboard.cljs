(ns editor.core.state.clipboard
  "Pasting into the editor. Original: editor.core.state.clipboard.
  The editor's own copies carry their blocks (hiccup) and paste as they
  were. Pasting goes through common.clipboard.state/handle-paste, to the
  paste-handler of the editor. What a paste keeps is what the object type
  of the editor supports (board.editor.state: its block tags and marks),
  and :shortcodes: in it are emojis. Files pasted into a doc are uploaded
  and become its image and attachment blocks (paste-images, paste-attachments)."
  (:require [app.snackbar.state]
            [board.attachment.model :as attachment-model]
            [board.attachment.state :as attachment]
            [board.editor.state :as editor]
            [board.text.layout :as layout]
            [cljs.reader :as reader]
            [clojure.string :as str]
            [common.clipboard.state :as clipboard]
            [common.reactions.state.emoji]
            [editor.core.model.emoji :as emoji]
            [editor.core.model.html :as html-model]
            [editor.core.model.nodes :as nodes]
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [editor.core.views.input :as input]
            [editor.embed.state :as embed]
            [editor.image.state :as image]
            [editor.link.state :as link]
            [items.state :as items]
            [page.table.model :as table-model]
            [page.table.state :as table-state]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(defn- url? [s] (boolean (re-find #"^https?://\S+$" s)))

(defn- target
  "What a paste into editor `object-id` keeps: the block tags and marks its
  object type supports, and the emojis the :shortcodes: of the text are read
  with. Original: the supported tags the editor's config gives (PKd)."
  [db vk object-id]
  (let [{:keys [block-tags inline-tags]} (editor/editor-config (get-in (input/object db vk object-id) [:data :object-type]))]
    {:block-tags block-tags
     :inline-tags inline-tags
     :emojis (flow/sub db :common.reactions.state.emoji/emojis)
     :aliases (flow/sub db :common.reactions.state.emoji/aliases)}))

(defn- with-emojis
  "`blocks` with the :shortcodes: of their text made emojis."
  [blocks {:keys [emojis aliases]}]
  (if (seq emojis)
    (mapv (fn [b] (update b :leaves (fn [ls] (mapv #(update % :text emoji/replace-shortcodes emojis aliases) ls)))) blocks)
    blocks))

(defn- kept
  "`blocks` as the target keeps them."
  [blocks opts]
  (-> blocks (html-model/restrict opts) (with-emojis opts)))

(defn paste-link
  "A pasted URL becomes a link: of the selected text, which stays selected, else as its own
  text. Original: MKd (wKd, a selection linked by iKd)."
  [db vk object-id anchor focus url]
  (cond-> (link/insert-link db vk object-id url anchor focus (when (= anchor focus) :url))
    (not= anchor focus) (assoc ::input/caret {:anchor anchor :focus focus})))

(defn- block-at
  "The block the selection from `anchor` to `focus` starts in, of editor `object-id`."
  [db vk object-id anchor focus]
  (when-let [o (input/object db vk object-id)]
    (get-in o [:data :content (ffirst (input/ordered o anchor focus))])))

(defn- interoperable?
  "Whether pasted blocks all of `tag` take the kind of the block `target` (its tag) they are pasted
  into: a list item takes a list's or a paragraph's, a heading any text block's, a paragraph none.
  Original: interoperable-paste-block? (d0b)."
  [target tag]
  (let [own (:tag target :p)]
    (case own
      (:ul :ol) (contains? #{:ul :ol :p} tag)
      :checklist (contains? #{:ul :ol :checklist :p} tag)
      :title false
      (and (not= :p own) (not (input/atomic-tags own)) (not (input/atomic-tags tag)) (not= :code-block own)))))

(defn- as-target
  "`blocks` pasted into block `target`: of its kind when they are all of one kind that takes it.
  Original: f0b."
  [blocks target]
  (let [tag (:tag (first blocks))]
    (if (and target tag (every? #(= tag (:tag %)) blocks) (interoperable? target tag))
      (let [own (:tag target :p)]
        (mapv #(cond-> (assoc % :tag own)
                 ;; (Lists keep their levels, from the item's. Original: c0b.)
                 (#{:ul :ol :checklist} own) (assoc :indent (+ (:indent target 0) (:indent % 0)))
                 (not (#{:ul :ol :checklist} own)) (assoc :indent 0)
                 (not= :checklist own) (dissoc :checked?))
              blocks))
      blocks)))

(defn- text-lines-of
  "`text` as blocks that continue the one they are pasted into, a line each: each line ends it
  as Enter would. Original: m0b."
  [text]
  (for [line (str/split (str/replace text #"\r\n?" "\n") #"\n" -1)]
    {:leaves (if (seq line) [{:text line :marks []}] [])}))

(declare files-supported?)

(defn- paste-table
  "A table pasted into doc `object-id` (`rows`: [[cell-leaves]]): a table of its own, in place of the
  block at the selection when that is empty, else after it; its first cell has the caret.
  Original: the :table block of the markdown paste (JVb) inserted as a table."
  [db vk object-id anchor focus rows]
  (let [o (input/object db vk object-id)
        [start] (input/ordered o anchor focus)
        id (first start)
        blocks (input/sorted-blocks o)
        i (input/block-index blocks id)
        block (get-in o [:data :content id])
        replace? (and (= :p (:tag block :p)) (empty? (layout/block-text block)))
        before (nth blocks (if replace? (dec i) i) nil)
        after (nth blocks (inc i) nil)
        idx (str-index/key-between (some-> before val :idx) (some-> after val :idx))
        o' (cond-> o replace? (update-in [:data :content] dissoc id))
        db (cond-> (input/before-edit db o nil [anchor focus]) replace? (input/save-object vk o'))
        [head & row-items] (table-model/new-table (items/get-item db object-id) idx (count (first rows)) (count rows))
        cols (table-model/col-ids head)
        row-items (map (fn [row cells]
                         (assoc-in row [:data :cells]
                                   (into {} (for [[c leaves] (map vector cols cells) :when (seq leaves)]
                                              [c {:blocks {c {:tag :p :idx (str-index/with-site "12") :content (nodes/build leaves)}}
                                                  :marks #{}}]))))
                       row-items rows)
        db (-> (reduce items/upsert-item-and-sync db (cons head row-items))
               (input/reg-checkpoint object-id))]
    (table-state/focus-cell db (:item-id head) (table-state/first-cell db (:item-id head)) true)))

(defn paste-text
  "Pasted text: a URL links, other text is read as markdown (its headings,
  quotes and code too, where the editor has them), except in code, where it is
  lines of code. Original: SKd and p0b (block-supports-markdown-paste?, o0b)."
  [db vk object-id anchor focus text]
  (let [at (block-at db vk object-id anchor focus)]
    (cond
      (and (url? text) (not= :code-block (:tag at)))
      ;; A link to a task embeds it in a doc.
      (or (embed/paste-task-link db vk object-id anchor focus text)
          (paste-link db vk object-id anchor focus text))
      (= :code-block (:tag at))
      (input/insert-blocks! db vk object-id anchor focus (vec (text-lines-of text)))
      ;; A markdown table, in a doc: a table.
      (and (files-supported? db vk object-id) (mrkdwn/table text))
      (paste-table db vk object-id anchor focus (mrkdwn/table text))
      :else
      (input/insert-blocks! db vk object-id anchor focus
                            (as-target (kept (vec (mrkdwn/parse-blocks text {:structure? true :skip-empty? true}))
                                             (target db vk object-id))
                                       at)))))

(defn paste-plain-text
  "Pasted text as it is: its lines continue the block it goes in. Original: paste-plain-text (QKd, m0b)."
  [db vk object-id anchor focus text]
  (input/insert-blocks! db vk object-id anchor focus (vec (text-lines-of text))))

(def hiccup-type
  "The clipboard type the editor's copy keeps its blocks in."
  "application/x-boards-editor")

(defn paste-hiccup
  "Pastes `blocks` ([{:tag :indent :checked? :leaves}], the editor's own
  copy) at the selection. Original: paste-hiccup (gjf)."
  [db vk object-id anchor focus blocks]
  (input/insert-blocks! db vk object-id anchor focus (kept (vec blocks) (target db vk object-id))))

(defn- hiccup-in-html
  "The editor's own blocks a copy put in its HTML (the data-whi-clipboard of a span), as text."
  [html]
  (when (and (seq html) (str/includes? html "data-whi-clipboard"))
    (some-> (.parseFromString (js/DOMParser.) html "text/html")
            (.querySelector "[data-whi-clipboard]")
            (.getAttribute "data-whi-clipboard"))))

(defn- read-hiccup [s]
  (when (seq s)
    (try (let [v (reader/read-string s)] (when (and (vector? v) (every? map? v)) v))
         (catch :default _ nil))))

;; ---------------------------------------------------------------------------
;; Files

(defn files-supported?
  "Whether the editor of `object-id` takes files: a doc's does. Original: the
  attachments flag of the editor's config (BQ)."
  [db vk object-id]
  (= :page (get-in (input/object db vk object-id) [:data :object-type])))

(defn- attachment-block
  "The block of an attachment (a picture or any other file): an :attachment
  block, at the left of the text. Original: the attachment block of a doc."
  [attachment]
  {:tag :attachment :fit "text-left" :attachment attachment :content [] :indent 0})

(defn insert-attachment-block
  "Puts the block of `attachment` into doc `page-id` where the file was
  pasted: after block `after-id`, in place of it when that is an empty
  paragraph, with an empty paragraph after it when it is the last of the doc. The caret is on
  the block (it is selected, as the original's: what is typed then goes after it). The block is
  `block-id`."
  [db vk page-id after-id block-id attachment]
  (if-let [o (input/object db vk page-id)]
    (let [blocks (input/sorted-blocks o)
          i (or (input/block-index blocks after-id) (dec (count blocks)))
          after (get-in o [:data :content after-id])
          replace? (and after (= :p (:tag after :p)) (empty? (layout/block-text after)))
          prev (nth blocks (if replace? (dec i) i) nil)
          nxt (nth blocks (inc i) nil)
          idx (str-index/key-between (some-> prev val :idx) (some-> nxt val :idx))
          caret-id (if nxt (key nxt) (random-uuid))
          o (cond-> o replace? (update-in [:data :content] dissoc after-id))
          o (assoc-in o [:data :content block-id] (assoc (attachment-block attachment) :idx idx))
          o (if nxt o (assoc-in o [:data :content caret-id] {:tag :p :idx (str-index/key-between idx nil) :content []}))]
      (-> (input/save-object (input/before-edit db (input/object db vk page-id) nil) vk o)
          (assoc ::input/caret [block-id 0])
          ;; A picture is the selected block, to be sized, captioned, cropped.
          (cond-> (= :image (attachment-model/kind attachment)) (image/select page-id block-id))))
    db))

(flow/reg-event ::insert-attachment-block insert-attachment-block)

(defn update-attachment-block
  "Gives block `block-id` of doc `page-id` its attachment as the upload moved
  on (not an edit of the doc's of its own)."
  [db vk page-id block-id attachment]
  (if-let [o (input/object db vk page-id)]
    (if (get-in o [:data :content block-id])
      (input/save-object db vk (assoc-in o [:data :content block-id :attachment] attachment))
      db)
    db))

(flow/reg-event ::update-attachment-block update-attachment-block)

(defn remove-attachment-block
  "Takes the block of a file that failed to upload out of the doc."
  [db vk page-id block-id]
  (if-let [o (input/object db vk page-id)]
    (if (get-in o [:data :content block-id])
      (input/save-object db vk (update-in o [:data :content] dissoc block-id))
      db)
    db))

(flow/reg-event ::remove-attachment-block remove-attachment-block)

(defn paste-attachments
  "Uploads the pasted `files` and puts each into the doc as its image or
  attachment block, after the selection (which they replace). Original:
  paste-attachments (WKd) and paste-images (XKd)."
  [db vk object-id anchor focus files]
  (let [db (if (= anchor focus) db (input/insert-blocks! db vk object-id anchor focus [{:leaves []}]))
        caret (input/caret db)
        start (if (vector? caret) caret (if (map? caret) (:focus caret) anchor))
        ids (mapv (fn [_] (random-uuid)) files)]
    (doseq [[file block-id after-id] (map vector files ids (cons (first start) ids))]
      (attachment/upload-file!
       file
       {:on-initiated #(flow/dispatch ::insert-attachment-block vk object-id after-id block-id %)
        :on-completed #(flow/dispatch ::update-attachment-block vk object-id block-id %)
        :on-failed (fn [_code]
                     (flow/dispatch ::remove-attachment-block vk object-id block-id)
                     (flow/dispatch :app.snackbar.state/show-error
                                    {:title (str (or (not-empty (.-name ^js file)) "File") " could not be uploaded")}))}))
    db))

(flow/reg-event ::paste-attachments paste-attachments)

;; ---------------------------------------------------------------------------

(defn- code-object?
  "Whether the editor is that of a code object (board.code.state)."
  [db vk object-id]
  (= :code (get-in (input/object db vk object-id) [:data :object-type])))

(defn- code-syntax
  "The syntax pasted code takes: that of the code blocks pasted, else of the first the object has, else
  auto. Original: A1f (z1f of the pasted content, then of the content already there)."
  [db vk object-id blocks]
  (let [syntax-of (fn [bs] (some #(when (= :code-block (:tag %)) (:syntax %)) bs))
        existing (->> (get-in (input/object db vk object-id) [:data :content]) (sort-by (comp str :idx val)) (map val))]
    (or (syntax-of blocks) (syntax-of existing) :auto)))

(defn- as-code
  "Pasted `blocks` all code blocks of one syntax, whatever they were: the plugin of the code object
  (board.code.state/plugin). Original: A1f."
  [db vk object-id blocks]
  (let [syntax (code-syntax db vk object-id blocks)]
    (mapv #(-> % (assoc :tag :code-block :syntax syntax) (dissoc :indent)) blocks)))

(defn- text-lines
  "A block of `text` for each of its lines, their indentation kept."
  [text]
  (for [line (str/split (str/replace text #"\r\n?" "\n") #"\n" -1)]
    {:tag :code-block :leaves (if (seq line) [{:text line :marks []}] [])}))

(defn paste
  "What the clipboard holds, pasted at the selection: files in a doc are
  uploaded, the editor's own copy as it was, else text that reads as
  markdown is read as markdown, else HTML is read as blocks, else the text is
  pasted. Original: the editor's paste-handler (osd), whose branches are in
  this order."
  [db vk object-id anchor focus {:keys [text html hiccup files]}]
  (let [hiccup (or (not-empty hiccup) (hiccup-in-html html))
        opts (target db vk object-id)
        blocks (when (and (seq html) (not (and (seq text) (mrkdwn/markdown-text? text))))
                 (html-model/parse-blocks html opts))]
    (cond (and (seq files) (files-supported? db vk object-id)) (paste-attachments db vk object-id anchor focus (vec files))
          (and (code-object? db vk object-id) (not (read-hiccup hiccup)) (not blocks) (seq text))
          ;; Code is code line by line, indentation and all, in one syntax.
          (input/insert-blocks! db vk object-id anchor focus (as-code db vk object-id (vec (text-lines text))))
          (and (code-object? db vk object-id) (read-hiccup hiccup))
          (input/insert-blocks! db vk object-id anchor focus (as-code db vk object-id (kept (vec (read-hiccup hiccup)) opts)))
          (and (code-object? db vk object-id) blocks)
          (input/insert-blocks! db vk object-id anchor focus (as-code db vk object-id (vec blocks)))
          (read-hiccup hiccup) (paste-hiccup db vk object-id anchor focus (read-hiccup hiccup))
          ;; Into code, the text is code (its HTML isn't read).
          (and (seq text) (= :code-block (:tag (block-at db vk object-id anchor focus))))
          (paste-text db vk object-id anchor focus text)
          blocks (input/insert-blocks! db vk object-id anchor focus blocks)
          (seq text) (paste-text db vk object-id anchor focus text)
          :else db)))

(flow/reg-event ::paste paste)

(defmethod clipboard/paste-handler :editor
  ;; The editor is the target of a paste. Original: the osd method for the
  ;; editor target. With shift down, the text as it is, else nothing.
  [db {:keys [viewport-key editor-id anchor focus plain-text?]} data]
  (cond (and plain-text? (seq (:text data))) (paste-plain-text db viewport-key editor-id anchor focus (:text data))
        plain-text? db
        :else (paste db viewport-key editor-id anchor focus data)))

;; ---------------------------------------------------------------------------
;; Paste as

(defn- editor-ctx? [{:keys [type]}] (= :editor type))

(defmethod clipboard/paste-as-option [:editor :markdown] [_]
  ;; Original: the [:editor :markdown] xQ method ("Markdown"): the text of the
  ;; clipboard, read as markdown.
  {:title "Markdown" :icon :markdown-20
   :can-paste-as? (fn [{:keys [text]} ctx] (and (editor-ctx? ctx) (string? text) (not (str/blank? text))))
   :handler (fn [db {:keys [text]} {:keys [viewport-key editor-id anchor focus]}]
              (paste-text db viewport-key editor-id anchor focus text))})

(defmethod clipboard/paste-as-option [:editor :plain-text] [_]
  ;; Original: the [:editor :plain-text] xQ method ("Plain text", shift-defmod-v):
  ;; the text of the clipboard as it is.
  {:title "Plain text" :icon :paste-as-plain-text-20 :shortcut "shift-defmod-v"
   :can-paste-as? (fn [{:keys [text]} ctx] (and (editor-ctx? ctx) (string? text) (not (str/blank? text))))
   :handler (fn [db {:keys [text]} {:keys [viewport-key editor-id anchor focus]}]
              (paste-plain-text db viewport-key editor-id anchor focus text))})
