(ns editor.selection.plugin.contextbar.formatting.state
  "What the doc page's selection bar does to the selected blocks: puts them
  in a callout or not, copies them as Markdown, copies a link to them, pastes
  over them. Original: the selection-contextbar-formatting plugin's controls
  (JLd, KLd, XLd and the paste as of its overflow menu)."
  (:require [app.snackbar.state :as snackbar]
            [common.clipboard.state :as clipboard]
            [editor.core.model.ser.markdown :as markdown]
            [editor.core.state.clipboard :as editor-clipboard]
            [editor.core.state.upd :as upd]
            [editor.core.views.input :as input]
            [items.model :as items-model]
            [items.state]
            [items.url]
            [red.router :as router]
            [workspace.state.get]
            [uni.flow :as flow]))

(def block-kinds
  "The kinds of the bar's block type menu (the slash menu's block types)."
  [:p :h1 :h2 :h3 :ul :ol :checklist :code-block :togglelist])

(defn- update-selected
  "Object `object-id` with `f` applied to each selected block, saved as one
  edit, the selection kept."
  [db vk object-id anchor focus f]
  (if-let [o (input/object db vk object-id)]
    (let [o' (reduce (fn [o id] (update-in o [:data :content id] f))
                     o (upd/selected-block-ids o anchor focus))]
      (-> (input/save-object (input/before-edit db o nil) vk o')
          (assoc ::input/caret {:anchor anchor :focus focus})))
    db))

(defn set-callout
  "The selected blocks are in a callout, or not."
  [db vk object-id callout? anchor focus]
  (update-selected db vk object-id anchor focus
                   #(if callout? (assoc % :callout-level 1) (dissoc % :callout-level))))

(flow/reg-event ::set-callout set-callout)

(defn selection-blocks
  "The selected blocks of the object [id block] in order."
  [o anchor focus]
  (map (fn [id] (get-in o [:data :content id])) (upd/selected-block-ids o anchor focus)))

(defn- with-map-caret
  "A paste leaves its caret as a position; the bar's edits keep a selection."
  [db]
  (let [c (input/caret db)]
    (cond-> db (vector? c) (assoc ::input/caret {:anchor c :focus c}))))

(defn paste
  "Pastes `data` ({:text :html :files}, what the clipboard holds) over the
  selection. Original: XLd (paste into the editor)."
  [db vk object-id data anchor focus]
  (with-map-caret (editor-clipboard/paste db vk object-id anchor focus data)))

(flow/reg-event ::paste paste)

(defn paste-as
  "Pastes the clipboard's data (`::clipboard/set-clipboard-data`) as option
  `as` over the selection. Original: isd for the editor."
  [db vk object-id as anchor focus]
  (if-let [handler (:handler (clipboard/paste-as-option as))]
    (with-map-caret
     (handler db (flow/sub db ::clipboard/clipboard-data)
              {:type :editor :viewport-key vk :editor-id object-id :anchor anchor :focus focus}))
    db))

(flow/reg-event ::paste-as paste-as)

(defn copy-as-markdown!
  "Writes the selected blocks as Markdown to the clipboard. Original: JLd."
  [db vk object-id anchor focus]
  (when-let [o (input/object db vk object-id)]
    (let [[start end] (input/ordered o anchor focus)
          text (markdown/blocks->markdown (input/selection-blocks o start end))]
      (some-> js/navigator .-clipboard (.writeText text))))
  db)

(flow/reg-event ::copy-as-markdown copy-as-markdown!)

(defn block-link
  "The link to the block the selection starts in: the doc's link, @ the
  block's anchor. Original: KLd."
  [db vk object-id anchor focus]
  (when-let [o (input/object db vk object-id)]
    (let [[[block-id _]] (input/ordered o anchor focus)
          route (items.url/labeled-route (items.state/get-item db object-id)
                                         {:workspace-key (flow/sub db :workspace.state.get/active-workspace-key)})]
      (when route
        (str js/location.origin (router/path route) "@" (items-model/block-anchor block-id))))))

(defn copy-link-to-block
  "Writes the link to the selected block to the clipboard. Original: KLd."
  [db vk object-id anchor focus]
  (if-let [link (block-link db vk object-id anchor focus)]
    (do (some-> js/navigator .-clipboard (.writeText link))
        (snackbar/show-snackbar db {:title "Block link copied to clipboard" :icon :check-square-outline-20
                                    :icon-color "oklch(73% 0.108778 184)"}))
    db))

(flow/reg-event ::copy-link-to-block copy-link-to-block)
