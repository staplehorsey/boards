(ns board.attachment.editing
  "Editing the text of an attachment: a picture's caption under it, and the name
  a file's card shows (renaming; the file keeps its own name and shows it as the
  card's second line). Original: the :attachment methods of sO (the content to
  edit), T9 (the bar: the text bar for a picture, the file's own for a card; the
  latter in board.contextbar.state), LU (the text committed), POm (the
  placeholder) and O6c (where the editor sits); main.js:437525, 469195-469275."
  (:require [board.attachment.model :as model]
            [board.contextbar.state :as contextbar]
            [board.input.state]
            [board.editor.state :as editor]
            [board.editor.views :as editor-views]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.text.layout :as layout]
            [items.state :as items]
            [red.hooks :as hooks]
            [clojure.string :as str]
            [editor.core.views.input :as input]
            [editor.plugin.behavior :as behavior]
            [uni.flow :as flow]
            [uni.core.str-index :as str-index]))

(defn- file? [object] (not (model/media? object)))

;; A picture has the text bar while its caption is edited; a file keeps its bar
;; while it is renamed.
(defmethod contextbar/input-contextbar :attachment [object]
  (when (model/media? object) :subopt-text))

(defn- text-of
  "The plain text of the content of `object`, a line for each block."
  [object]
  (->> (get-in object [:data :content])
       (sort-by (comp str :idx val))
       (map (comp layout/block-text val))
       (str/join "\n")))

;; A file is renamed by editing the name its card shows: the editor starts on that
;; name as a paragraph. A picture's caption starts as an empty paragraph.
(defn- paragraph [text]
  {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content (if (str/blank? text) [] [text])}})

(defn- prepared
  "`object` with the paragraph its editor starts on, if it has none."
  [object]
  (cond
    (seq (get-in object [:data :content])) object
    (file? object) (assoc-in object [:data :content] (paragraph (model/display-name (model/attachment object))))
    :else (assoc-in object [:data :content] (paragraph ""))))

(defmethod editor/prepare-for-editing :attachment [object] (prepared object))

;; The editor needs its paragraph before it mounts, to select all of a name that is renamed.
(hooks/add-hook :board.input.state/did-set-input-object-id ::prepare
                (fn [db id]
                  (let [object (items/get-item db id)]
                    (if (and object (= :attachment (get-in object [:data :object-type])) (empty? (get-in object [:data :content])))
                      (upd/update-object-f db id #(render/render-object (prepared %) (placeholder/render-context db (:parent-id %))))
                      db))))

;; Editing ends: a file's name is the text (none: its own name again) and its card
;; keeps no content; a picture left without text has none.
(defmethod editor/on-finish-editing :attachment [object]
  (let [text (text-of object)]
    (if (file? object)
      (-> object
          (update-in [:data :attachment] (fn [a] (if (str/blank? text) (dissoc a :file-name-override) (assoc a :file-name-override text))))
          (update :data dissoc :content :marks :only-block-tag))
      (cond-> object
        (str/blank? text) (update :data dissoc :content :marks :only-block-tag)))))

(defmethod editor/after-finish-editing :attachment [db object]
  (upd/update-object db (render/render-object object (placeholder/render-context db (:parent-id object)))))

(def ^:private plugin-id (keyword "board.attachment.state" "plugin"))

;; Enter finishes a rename; a caption goes on to another paragraph.
(defmethod behavior/on-key-down-shared [plugin-id "enter"]
  [_ {:keys [vk editor-id]} ^js e]
  (when (file? (input/object @flow/app-db vk editor-id))
    (.preventDefault e)
    (flow/dispatch :board.input.state/unset-input-object-id)
    true))

(defmethod editor-views/placeholder-text :attachment [object]
  (if (file? object)
    ;; The name the card would show for the file itself.
    (model/display-name (dissoc (model/attachment object) :file-name-override))
    "Add text"))

(defmethod editor-views/editor-rect :attachment [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])]
    (if (file? object)
      ;; Over the name the card shows: as wide as the name is.
      (let [text (text-of object)
            text (if (empty? (get-in object [:data :content])) (model/display-name (model/attachment object)) text)]
        {:x (+ x 56) :y (+ y 8) :width (layout/measure text 16) :height 20})
      {:x x :y (+ y height 4) :width width :height (max 24 (or (get-in object [:data :text-rect :height]) 0))})))

(defmethod editor-views/text-style :attachment [object]
  (if (file? object)
    {:font-size 16 :align :left :line-height "20px" :padding {:top 0 :right 0 :bottom 0 :left 0}}
    {:font-size (get render/text-font-sizes (get-in object [:data :style :font-size] :m) 18)
     :align :center :padding {:top 0 :right 10 :bottom 0 :left 10}}))
