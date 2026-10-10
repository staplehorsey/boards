(ns editor.block-button.views
  "The handle left of the hovered block of a doc: its icon is the block's
  type; clicking it opens the block menu (editor.block-menu), dragging it
  moves the block, or the selected blocks it is one of (editor.reorder).
  Original: editor.block-button.state and page.block-button.*."
  (:require [common.icon :as icon]
            [editor.block-menu.state :as menu]
            [editor.core.state.hover :as hover]
            [editor.core.views.input :as input]
            [editor.reorder.state :as reorder]
            [editor.reorder.views :as reorder-views]
            [page.state :as page]
            [uni.flow :as flow]))

(def ^:private icons
  {:p :text-paragraph-20 :h1 :text-h1-20 :h2 :text-h2-20 :h3 :text-h3-20 :code-block :text-code-20
   :ul :text-list-unordered-20 :ol :text-list-ordered-20 :checklist :text-checklist-20})

(defn- dragged-ids
  "The blocks a drag from the handle of `block-id` takes: the blocks of the
  selection when the block is among them, else the block."
  [editor-id block-id]
  (let [{:keys [object-id anchor focus]} (input/selection @flow/app-db)
        ids (when-let [o (page/editable @flow/app-db editor-id)] (mapv key (input/sorted-blocks o)))
        [a f] (map #(.indexOf (to-array ids) (when (vector? %) (first %))) [anchor focus])
        [lo hi] [(min a f) (max a f)]
        picked (when (and (= object-id editor-id) (not (neg? lo)) (< lo hi)) (subvec ids lo (inc hi)))]
    (if (some #{block-id} picked) (vec (remove #{(first ids)} picked)) [block-id])))

(defonce ^{:private true :doc "The blocks the drag that is about to start takes (read when the
  mouse goes down, while the selection is still the one that was made)."}
  taken (atom nil))

(defn pointer-handlers
  "The handlers of the content element `content-ref` of a doc that follow the
  pointer: the block it is at shows its handle."
  [content-ref]
  {:on-mouse-move (fn [^js e]
                    (when-let [[id _] (some-> (.-current content-ref) (reorder-views/target-at (.-clientY e)))]
                      (flow/dispatch ::hover/set-pointer-block-id id)))
   :on-mouse-leave (fn [_] (flow/dispatch ::hover/set-pointer-block-id nil))})

(defn handle
  "The handle of block `block-id` (of type `tag`) of doc `editor-id`; the one
  of the block the pointer is at is the darker. An empty paragraph's is the
  blue Add block button, 36px left of the text. Original: fWf (\"Add block\" for
  an empty block, else \"Change block\")."
  [editor-id block-id tag pointer? in-callout? & {:keys [empty?]}]
  [:span {:content-editable false :data-wc "block-handle" :role "button" :tab-index 0 :draggable true
          :aria-label (if empty? "Add block" "Change block") :aria-description (if empty? "Add block" "Change block")
          :style (if empty?
                   {:position :absolute :left (if in-callout? "-76px" "-36px") :top 0 :width "32px" :height "26px" :user-select :none
                    :display :flex :align-items :center :justify-content :center
                    :color "var(--us-fg-accent-blue-5536ed72)" :cursor :pointer}
                   {:position :absolute :left (if in-callout? "-68px" "-28px") :top "3px" :width "20px" :height "20px" :user-select :none
                    :color (if pointer? "var(--us-fg-subtler-5522f09d)" "var(--us-fg-subtlest-275828fc)") :cursor :pointer})
          :on-mouse-down (fn [_] (reset! taken (dragged-ids editor-id block-id)))
          :on-click (fn [^js e]
                      (.stopPropagation e)
                      (flow/dispatch (if empty? ::menu/open-insert ::menu/open) editor-id block-id))
          :on-drag-start (fn [^js e]
                           (set! (.-effectAllowed (.-dataTransfer e)) "move")
                           (.setData (.-dataTransfer e) "text/plain" "")
                           (flow/dispatch-sync ::reorder/drag-start editor-id (or @taken [block-id])))
          :on-drag-end (fn [_] (flow/dispatch ::reorder/drag-end))}
   [icon/icon {:icon (if empty? :add-square-outline-20 (icons tag :text-paragraph-20))}]])
