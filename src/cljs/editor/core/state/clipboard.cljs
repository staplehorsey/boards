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
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [editor.core.views.input :as input]
            [editor.embed.state :as embed]
            [editor.image.state :as image]
            [editor.link.state :as link]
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
  "A pasted URL becomes a link. Original: MKd."
  [db vk object-id anchor focus url]
  (link/insert-link db vk object-id url anchor focus (when (= anchor focus) :url)))

(defn paste-text
  "Pasted text: a URL links, other text is read as markdown (its headings,
  quotes and code too, where the editor has them). Original: SKd."
  [db vk object-id anchor focus text]
  (if (url? text)
    ;; A link to a task embeds it in a doc.
    (or (embed/paste-task-link db vk object-id anchor focus text)
        (paste-link db vk object-id anchor focus text))
    (input/insert-blocks! db vk object-id anchor focus
                          (kept (vec (mrkdwn/parse-blocks text {:structure? true})) (target db vk object-id)))))

(defn paste-plain-text
  "Pasted text as it is, a paragraph to each line. Original: paste-plain-text (QKd)."
  [db vk object-id anchor focus text]
  (input/insert-text-blocks! db vk object-id anchor focus text))

(def hiccup-type
  "The clipboard type the editor's copy keeps its blocks in."
  "application/x-boards-editor")

(defn paste-hiccup
  "Pastes `blocks` ([{:tag :indent :checked? :leaves}], the editor's own
  copy) at the selection. Original: paste-hiccup (gjf)."
  [db vk object-id anchor focus blocks]
  (input/insert-blocks! db vk object-id anchor focus (kept (vec blocks) (target db vk object-id))))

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
  paragraph. The caret goes to the block after it, an empty paragraph when
  the file was the last of the doc. The block is `block-id`."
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
          (assoc ::input/caret [caret-id 0])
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
  (let [opts (target db vk object-id)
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
          blocks (input/insert-blocks! db vk object-id anchor focus blocks)
          (seq text) (paste-text db vk object-id anchor focus text)
          :else db)))

(flow/reg-event ::paste paste)

(defmethod clipboard/paste-handler :editor
  ;; The editor is the target of a paste. Original: the osd method for the
  ;; editor target.
  [db {:keys [viewport-key editor-id anchor focus]} data]
  (paste db viewport-key editor-id anchor focus data))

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
