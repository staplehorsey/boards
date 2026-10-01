(ns editor.core.views.input
  "Text input into the board text editor: inserting typed text, deleting and
  splitting paragraphs at the caret. Each edit saves the object (re-rendered)
  so the canvas shows it. Original: editor.core.views.input (the slate-style
  input handling of the editor).
  TODO(port): selections spanning text, marks, lists, IME composition, paste,
  word deletion, undo inside the editor (editor.core.state.undo)."
  (:require [account.state.user]
            [editor.spelling.state]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.text.layout :as layout]
            [uni.flow :as flow]))

(defn- object [db {:keys [file-id]} id] (get-in db [:items file-id :woc :items id]))

(defn- first-edit
  "What an object gains once it has text."
  [object user-id]
  (cond-> (update object :data #(merge {:only-block-tag :p :marks #{}} %))
    (= :simple-note (get-in object [:data :object-type]))
    (update :data #(merge {:author-id user-id} %))))

(defn save-content
  "Saves `object` with block `block-id`'s text set to `text`."
  [db vk object block-id text]
  (let [user-id (flow/sub db :account.state.user/user-id)
        o (cond-> (assoc-in object [:data :content block-id :content] (if (empty? text) [] [text]))
            (seq text) (first-edit user-id))]
    (-> (upd/update-object db (render/render-object o (placeholder/render-context db (:file-id vk))))
        ;; The spelling plugin's change hook checks the changed blocks once
        ;; typing pauses. Original: WQm :spelling.
        (flow/dispatch-debounced 100 :editor.spelling.state/spellcheck-dirty-blocks (:item-id object)))))

(defn insert-replacement-text!
  "Inserts `text` at `offset` in block `block-id` of the edited object. With
  :replace-rest? the text replaces everything after the insertion point (a
  selection to the end, such as all of the text). Original:
  insert-replacement-text!.
  TODO(port): replacing selections that end before the end of the text."
  [db vk object-id block-id offset text & {:keys [replace-rest?]}]
  (if-let [o (object db vk object-id)]
    (let [current (layout/block-text (get-in o [:data :content block-id]))
          offset (min offset (count current))
          o (if replace-rest?
              (let [idx (get-in o [:data :content block-id :idx])]
                (update-in o [:data :content] #(into {} (remove (fn [[_ b]] (pos? (compare (:idx b) idx)))) %)))
              o)]
      (save-content db vk o block-id (str (subs current 0 offset) text (if replace-rest? "" (subs current offset)))))
    db))

(flow/reg-event ::insert-replacement-text! insert-replacement-text!)

(defn delete-backward!
  "Deletes the character before the caret, joining paragraphs at a block start."
  [db vk object-id block-id offset]
  (if-let [o (object db vk object-id)]
    (let [blocks (vec (sort-by (comp str :idx val) (get-in o [:data :content])))
          i (first (keep-indexed (fn [i [id _]] (when (= id block-id) i)) blocks))
          current (layout/block-text (get-in o [:data :content block-id]))]
      (cond
        (pos? offset)
        (save-content db vk o block-id (str (subs current 0 (dec offset)) (subs current offset)))

        (and i (pos? i))
        (let [[prev-id prev] (nth blocks (dec i))
              joined (str (layout/block-text prev) current)
              o (update-in o [:data :content] dissoc block-id)]
          (save-content db vk o prev-id joined))

        :else db))
    db))

(flow/reg-event ::delete-backward! delete-backward!)

(defn- idx-after
  "An :idx sorting after `idx` (and before `next-idx`, when given)."
  [idx next-idx]
  (let [candidate (str idx "5")]
    (if (and next-idx (>= (compare candidate next-idx) 0)) (str idx "0" "5") candidate)))

(defn insert-paragraph!
  "Splits block `block-id` at `offset`. Returns the db; the new block's id is
  `new-id`."
  [db vk object-id block-id offset new-id]
  (if-let [o (object db vk object-id)]
    (let [blocks (vec (sort-by (comp str :idx val) (get-in o [:data :content])))
          i (first (keep-indexed (fn [i [id _]] (when (= id block-id) i)) blocks))
          block (get-in o [:data :content block-id])
          current (layout/block-text block)
          next-idx (some-> (get blocks (inc i)) val :idx)
          tail (subs current (min offset (count current)))
          o (assoc-in o [:data :content new-id] {:tag (:tag block :p) :idx (idx-after (:idx block) next-idx)
                                                 :content (if (empty? tail) [] [tail])})]
      (save-content db vk o block-id (subs current 0 (min offset (count current)))))
    db))

(flow/reg-event ::insert-paragraph! insert-paragraph!)
