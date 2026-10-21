(ns editor.core.views.input
  "Text input into the board text editor: inserting typed and pasted text,
  deleting characters, words and selections, and splitting paragraphs, all
  keeping the marks of the text around them. Each edit saves the object
  (re-rendered) so the canvas shows it. Original: editor.core.views.input
  (the slate-style input handling of the editor)."
  (:refer-clojure :exclude [split-at])
  (:require [account.state.user]
            [app.transit :as transit]
            [board.contextbar.freeze :as bar-freeze]
            [clojure.string :as str]
            [editor.core.model.frame :as frame-model]
            [editor.spelling.state]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.text.layout :as layout]
            [editor.core.model.nodes :as nodes]
            [editor.plugin.hooks :as hooks]
            [items.state :as items]
            [items.sync.diff :as diff]
            [page.model :as page-model]
            [page.state :as page]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def ^:private frame? frame-model/frame?)

(def editable
  "`o` as the editor sees it: a frame's name is edited as one paragraph."
  frame-model/editable)

(defn- stored
  "`o` as saved: a frame keeps the text of its paragraphs as :text."
  [o]
  (if (frame? o)
    (let [text (str/join "\n" (map (comp layout/block-text val) (sort-by (comp str :idx val) (get-in o [:data :content]))))]
      (-> o (update :data dissoc :content) (assoc-in [:data :text] text)))
    o))

(defn object
  "The object `id` as the editor sees it: an object of the board of the
  viewport `vk`, or, in a doc page's editor (`:page?` in `vk`), the page
  itself, whose blocks are its content."
  [db {:keys [file-id page? draft-id]} id]
  (cond
    draft-id (get-in db [::drafts draft-id])
    page? (some-> (page/editable db id) (assoc-in [:data :object-type] :page))
    :else (editable (get-in db [:items file-id :woc :items id]))))

(flow/reg-sub ::draft (fn [db id] (get-in db [::drafts id])))

(defn make-draft
  "A comment draft: an editor content of its own (not an item), one block
  per line of `text`, keyed by `id`."
  [db id text]
  (assoc-in db [::drafts id]
            {:item-id id :data {:object-type :comment
                                :content (into {} (map-indexed (fn [i line] [(random-uuid) {:tag :p :idx (str (inc i)) :content (if (seq line) [line] [])}])
                                                               (clojure.string/split (or text "") #"\n" -1)))}}))

(defn draft-text [db id]
  (let [blocks (sort-by (comp str :idx val) (get-in db [::drafts id :data :content]))]
    (clojure.string/join "\n" (map (comp layout/block-text val) blocks))))

(defn drop-draft [db id] (update db ::drafts dissoc id))

(defn- first-edit
  "What an object gains once it has text."
  [object user-id]
  (let [object-type (get-in object [:data :object-type])]
    (cond-> object
      ;; A wireframe component's text, and a table's, carry no block tag or
      ;; marks of their own (a cell's are in its row).
      (not (or (str/starts-with? (name (or object-type :none)) "w-") (= :fresh-table object-type)))
      (update :data #(merge {:only-block-tag :p :marks #{}} %))
      (#{:simple-note :w-annotation} object-type)
      (update :data #(merge {:author-id user-id} %)))))

(declare record-changes)

(defn- doc-snapshot
  "What a doc is made of in the store, for what an edit changes of it: its file's data, its blocks'
  data by id, and the other items under it (nests, tables) by id."
  [db id]
  (let [children (items/children db id)
        live (remove #(or (:deleted %) (items/removed? %)) (vals children))]
    {:file (:data (items/get-item db id))
     :blocks (into {} (comp (filter #(= :block (:item-type %))) (map (juxt :item-id :data))) live)
     :others (into {} (comp (remove #(= :block (:item-type %))) (map (juxt :item-id :data))) live)}))

(def ^:private parent-pad
  "The room a shape keeps below and right of an object in it that it grows around."
  16)

(defn- grow-parent-shape
  "A shape that `o` (just saved, rendered) lies in grows to hold it when it
  runs past the shape's bottom or right edge: a text typed into a shape whose
  own text is its header. Beyond the original, where the text runs out of the
  shape. Its size it was drawn at grows too, which its own text grows it from
  (board.object.render/grown-to-text), or it would shrink back on its next
  render."
  [db file-id o]
  (let [parent (some->> (get-in o [:data :parent-object-id]) (items/get-item db))
        r (get-in o [:data :rect])
        pr (get-in parent [:data :rect])]
    (if (and parent (not (:deleted parent)) (= :shape (get-in parent [:data :object-type]))
             (zero? (mod (get-in parent [:data :angle] 0) 360))
             (every? number? (map r [:x :y :width :height]))
             (every? number? (map pr [:x :y :width :height])))
      (let [w (max (:width pr) (- (+ (:x r) (:width r) parent-pad) (:x pr)))
            h (max (:height pr) (- (+ (:y r) (:height r) parent-pad) (:y pr)))]
        (if (and (= w (:width pr)) (= h (:height pr)))
          db
          (let [ideal (get-in parent [:data :ideal-size])
                parent (cond-> (update-in parent [:data :rect] assoc :width w :height h)
                         (number? (:width ideal)) (update-in [:data :ideal-size :width] max w)
                         (number? (:height ideal)) (update-in [:data :ideal-size :height] max h))]
            (upd/update-object db (render/render-object parent (placeholder/render-context db file-id))))))
      db)))

(defn save-object
  "Saves the edited `o` (as the editor sees it), rendered; a doc page is
  saved as it is."
  [db vk o]
  (cond
    (:draft-id vk)
    (hooks/run hooks/on-content-changed-hook (assoc-in db [::drafts (:draft-id vk)] o) (:item-id o))
    (:page? vk)
    (let [id (:item-id o)
          before (doc-snapshot db id)
          db' (page/save db (update o :data dissoc :object-type))]
      (hooks/run hooks/on-content-changed-hook (record-changes db' id before (doc-snapshot db' id)) id))
    :else
    (let [user-id (flow/sub db :account.state.user/user-id)
          has-text? (some (comp seq layout/block-text val) (get-in o [:data :content]))
          o (cond-> o (and has-text? (not (frame? o))) (first-edit user-id))
          o (render/render-object (stored o) (placeholder/render-context db (:file-id vk)))]
      ;; The plugins' content-changed hooks (the spelling plugin checks the
      ;; changed blocks once typing pauses).
      (hooks/run hooks/on-content-changed-hook
                 (-> (upd/update-object db o) (grow-parent-shape (:file-id vk) o))
                 (:item-id o)))))

;; ---------------------------------------------------------------------------
;; Positions: [block-id offset], offsets counting the characters of the
;; block's text (a soft return is one).

(defn sorted-blocks
  "The blocks of `o` in document order: [[id block] …]."
  [o]
  (vec (sort-by (comp str :idx val) (get-in o [:data :content]))))

(defn block-index [blocks id] (first (keep-indexed (fn [i [bid _]] (when (= bid id) i)) blocks)))

(defn ordered
  "[start end] of positions `a` and `b` in document order."
  [o a b]
  (let [blocks (sorted-blocks o)
        k (fn [[id off]] [(or (block-index blocks id) -1) off])]
    (if (pos? (compare (k a) (k b))) [b a] [a b])))

(defn block-content [o id] (get-in o [:data :content id :content] []))

(defn delete-between
  "`o` without the text from `start` to `end` (in order): the blocks between
  them go, the end's block joins the start's."
  [o [sid soff :as start] [eid eoff :as end]]
  (if (= start end)
    o
    (if (= sid eid)
      (update-in o [:data :content sid :content] nodes/delete-range soff eoff)
      (let [blocks (sorted-blocks o)
            i (block-index blocks sid)
            j (block-index blocks eid)
            [before _] (nodes/split-leaves (nodes/leaves (block-content o sid)) soff)
            [_ after] (nodes/split-leaves (nodes/leaves (block-content o eid)) eoff)
            gone (map first (subvec blocks (inc i) (inc j)))]
        (-> o
            (assoc-in [:data :content sid :content] (nodes/build (concat before after)))
            (update-in [:data :content] #(apply dissoc % gone)))))))

(defn insert-at
  "`o` with `text` inserted at `pos`, marked `marks`."
  [o [id off] text marks]
  (update-in o [:data :content id :content] (fnil nodes/insert-text []) off text marks))

(defn split-at
  "`o` with block `id` split at `off`: the text after it moves to a new
  block `new-id` of the same kind and indent."
  [o [id off] new-id]
  (let [blocks (sorted-blocks o)
        i (block-index blocks id)
        block (get-in o [:data :content id])
        next-idx (some-> (get blocks (inc i)) val :idx)
        [before after] (nodes/split-leaves (nodes/leaves (:content block)) off)]
    (-> o
        (assoc-in [:data :content id :content] (nodes/build before))
        (assoc-in [:data :content new-id]
                  (cond-> {:tag (if (#{:title :h1 :h2 :h3 :togglelist} (:tag block)) :p (:tag block :p)) :idx (str-index/key-between (:idx block) next-idx)
                           :content (nodes/build after)}
                    (and (:indent block) (not (#{:title :h1 :h2 :h3 :togglelist} (:tag block)))) (assoc :indent (:indent block))
                    (= :togglelist (:tag block)) (assoc :indent (inc (:indent block 0)))
                    (and (= :code-block (:tag block)) (:syntax block)) (assoc :syntax (:syntax block))
                    (pos? (:quote-level block 0)) (assoc :quote-level (:quote-level block))
                    (pos? (:callout-level block 0)) (assoc :callout-level (:callout-level block)))))))

(defn- word-start
  "Where the word before `off` in `text` starts (spaces before the caret
  go with it)."
  [text off]
  (let [before (subs text 0 off)]
    (- off (count (re-find #"\S*\s*$" before)))))

(defn- word-end [text off]
  (+ off (count (re-find #"^\s*\S*" (subs text off)))))

(defn- surrogate-pair-at?
  "Whether the two UTF-16 units of `text` from `i` are one character (an emoji, a
  letter outside the basic plane), which a step over a character keeps whole."
  [text i]
  (and (>= i 0) (< (inc i) (count text))
       (<= 0xD800 (.charCodeAt text i) 0xDBFF)
       (<= 0xDC00 (.charCodeAt text (inc i)) 0xDFFF)))

(defn prev-pos
  "The position one character (or `unit` :word) before `pos`: the end of
  the block before at a block's start. A character is a code point, as a
  node of the original's text is (page.model), so an emoji goes whole."
  [o [id off] unit]
  (let [text (nodes/text (block-content o id))]
    (if (pos? off)
      [id (case unit :word (word-start text off) :line 0 (if (surrogate-pair-at? text (- off 2)) (- off 2) (dec off)))]
      (let [blocks (sorted-blocks o)
            i (block-index blocks id)]
        (if (and i (pos? i))
          (let [[pid pb] (nth blocks (dec i))] [pid (count (nodes/text (:content pb)))])
          [id off])))))

(defn next-pos
  [o [id off] unit]
  (let [text (nodes/text (block-content o id))]
    (if (< off (count text))
      [id (case unit :word (word-end text off) :line (count text) (if (surrogate-pair-at? text off) (+ off 2) (inc off)))]
      (let [blocks (sorted-blocks o)
            i (block-index blocks id)]
        (if-let [[nid _] (get blocks (inc i))] [nid 0] [id off])))))

;; ---------------------------------------------------------------------------
;; The editor's undo history: the object's content before each checkpoint.
;; Typing continues a checkpoint until a space or a line break follows a
;; word, deleting continues one until something else is done.
;; Original: editor.core.state.undo (reg-checkpoint SO, q2b).

(defn- whitespace-input? [input]
  (or (#{:enter :shift-enter} input) (and (string? input) (boolean (re-find #"^\s+$" input)))))

(defn- checkpoint?
  "Whether an edit of kind `input` after one of kind `prev` starts a new
  checkpoint. Original: q2b."
  [prev input]
  (cond (nil? input) true
        (= :delete prev) (not= prev input)
        ;; (What is typed on the new line after Enter is the same step: the line goes with its text.)
        (string? input) (and (whitespace-input? input) (not (whitespace-input? prev)))
        :else (string? prev)))

(defn- history [db id] (get-in db [::undo id]))

(defn before-edit
  "Records the edit of kind `input` (typed text, :enter, :delete …) about to
  change object `o`, made on `selection` ([anchor focus]), which undoing
  the edit puts back. Original: save-initial-selection and reg-checkpoint
  of editor.core.state.undo."
  ([db o input] (before-edit db o input nil))
  ([db o input selection]
   (let [id (:item-id o)
         content (get-in o [:data :content])
         {:keys [dirty? prev base]} (history db id)]
     (update-in db [::undo id]
                (fn [h]
                  (cond-> (assoc h :prev input :redo [])
                    (not dirty?) (assoc :dirty? true :base {:content content :selection selection})
                    (and dirty? (checkpoint? prev input)) (-> (update :undo (fnil conj []) base)
                                                              (assoc :base {:content content :selection selection}))))))))

(defn save-initial-selection
  "Starts the history entry of the edits to come: object `id` as it is, and
  the selection ([anchor focus]) undoing them puts back. Original:
  editor.core.state.undo/save-initial-selection (sdd)."
  [db vk id selection]
  (let [o (object db vk id)
        h (history db id)]
    (if o
      ;; A run of edits in progress ends here: this one is undone on its own.
      (assoc-in db [::undo id] (cond-> (assoc h :dirty? true :redo [] :prev nil
                                              :base {:content (get-in o [:data :content]) :selection selection})
                                 (:dirty? h) (update :undo (fnil conj []) (:base h))))
      db)))

(defonce ^{:doc "(fn [db redo?]) that undoes or redoes the board's last checkpoint (registered by
  board.editor.state, which has the board's undo)."}
  board-undo-fn (atom nil))

(defn record-changes
  "Notes what an edit of doc `id` changed (its blocks and file, before and after) in the history entry
  being made: undoing it then undoes those, on what the doc is by then (what others did to other
  keys stays). An edit that changed other items (nests, tables) can only be undone whole: the entry
  is marked :partial?."
  [db id before after]
  (if-not (:dirty? (history db id))
    db
    (let [ids (distinct (concat (keys (:blocks before)) (keys (:blocks after))))
          changes (concat (for [bid ids
                                :let [b (get (:blocks before) bid) a (get (:blocks after) bid)]
                                :when (not (identical? a b))]
                            [bid b a])
                          (when-not (identical? (:file before) (:file after)) [[id (:file before) (:file after)]]))
          other? (not (every? #(identical? (get (:others before) %) (get (:others after) %))
                              (distinct (concat (keys (:others before)) (keys (:others after))))))]
      (update-in db [::undo id :base]
                 (fn [base]
                   (cond-> (update base :touched
                                   (fn [t] (reduce (fn [t [bid b a]]
                                                     (update t bid (fn [x] {:before (if x (:before x) b) :after a})))
                                                   (or t {}) changes)))
                     other? (assoc :partial? true)))))))

(defn- put-block
  "Block `bid` of doc `id` with `data` (nil: gone)."
  [db id bid data]
  (let [cur (items/get-item db bid)]
    (cond
      (and (nil? data) cur (not (:deleted cur))) (items/upsert-item-and-sync db (assoc cur :deleted (transit/now)))
      (nil? data) db
      cur (items/upsert-item-and-sync db (assoc cur :data data :deleted nil))
      :else (items/upsert-item-and-sync db (page-model/block-item (items/get-item db id) bid data)))))

(defn- step-back
  "What the changes of an undone run were (`touched`, {id {:before :after}}) undone in doc `id`: each
  block takes its text back by what the run changed in it, not by the data it had, so what others
  changed in the same block since stays."
  [db id touched]
  (reduce (fn [db [bid {:keys [before after]}]]
            (let [cur (if (= bid id)
                        (:data (items/get-item db id))
                        (let [item (items/get-item db bid)] (when (and item (not (:deleted item))) (:data item))))]
              (cond
                (= bid id) (items/upsert-item-and-sync db (assoc (items/get-item db id) :data (diff/apply-diff cur (diff/diff after before))))
                (nil? before) (put-block db id bid nil)
                (or (nil? after) (nil? cur)) (put-block db id bid before)
                :else (put-block db id bid (diff/apply-diff cur (diff/diff after before))))))
          db touched))

(defn- swapped [touched]
  (into {} (map (fn [[bid {:keys [before after]}]] [bid {:before after :after before}])) touched))

(defn reg-board-checkpoint
  "A board change made while editing is a history entry of the editor's own:
  undoing past it undoes the board's checkpoint (the :input-undo? of the
  board's undo). Original: ERm of board.undo.state/reg-checkpoint."
  [db id]
  (let [h (history db id)
        h (if (:dirty? h) (-> h (update :undo (fnil conj []) (:base h)) (assoc :dirty? false)) h)]
    (assoc-in db [::undo id] (-> h (update :undo (fnil conj []) {:board-undo? true}) (assoc :redo [] :prev nil)))))

(defn reg-checkpoint
  "Ends the history entry being made: the edits since it started are undone
  together. Original: editor.core.state.undo/reg-checkpoint (SO)."
  [db id]
  (let [h (history db id)]
    (if (:dirty? h)
      (assoc-in db [::undo id] (-> h (update :undo (fnil conj []) (:base h)) (assoc :dirty? false :prev nil)))
      db)))

(defn end-position [o]
  (when-let [[id b] (peek (sorted-blocks o))] [id (count (nodes/text (:content b)))]))

(declare save-object)

(defn undo
  "Takes the edited object back to its last checkpoint (with `redo?`, on to
  the next one undone), the selection the edit began with selected again.
  Original: editor.core.state.undo/undo (qdd)."
  [db vk object-id redo?]
  (if-let [o (object db vk object-id)]
    (let [content (get-in o [:data :content])
          h (history db object-id)
          h (if (:dirty? h) (-> h (update :undo (fnil conj []) (:base h)) (assoc :dirty? false)) h)
          [from to] (if redo? [:redo :undo] [:undo :redo])
          ;; Where the caret is now: redoing (or undoing the redo) puts it back there.
          now (let [{:keys [object-id anchor focus]} (::selection db)]
                (when (and (= object-id (:item-id o)) anchor focus) [anchor focus]))]
      (if-let [{target :content [anchor focus] :selection board-undo? :board-undo? touched :touched partial? :partial?} (peek (get h from))]
        (cond
          board-undo?
          (cond-> (assoc-in db [::undo object-id] (-> h (update from pop) (update to (fnil conj []) {:board-undo? true}) (assoc :prev nil)))
            @board-undo-fn (@board-undo-fn redo?))
          ;; A doc: what the run changed is undone in the doc as it is now, so the text others typed
          ;; meanwhile stays, and so does what they did to the same block.
          (and (:page? vk) (seq touched) (not partial?))
          (let [db (step-back db object-id touched)]
            (-> db
                (assoc-in [::undo object-id] (-> h (update from pop) (update to (fnil conj []) {:touched (swapped touched) :selection now}) (assoc :prev nil)))
                (dissoc ::pending-marks)
                (assoc ::caret (cond (nil? anchor) (end-position (object db vk object-id))
                                     (= anchor focus) anchor
                                     :else {:anchor anchor :focus focus}))))
          :else
          (let [o (assoc-in o [:data :content] target)]
          (-> (save-object db vk o)
              (assoc-in [::undo object-id] (-> h (update from pop) (update to (fnil conj []) {:content content :selection now}) (assoc :prev nil)))
              (dissoc ::pending-marks)
              (assoc ::caret (cond (nil? anchor) (end-position o)
                                   (= anchor focus) anchor
                                   :else {:anchor anchor :focus focus})))))
        (assoc-in db [::undo object-id] h)))
    db))

(defn clear-history
  "Forgets the editor's history of object `id` (editing ends)."
  [db id]
  (update db ::undo dissoc id))

;; ---------------------------------------------------------------------------
;; Edits. Each saves the object and leaves where the caret goes in ::caret.

(defn caret [db] (::caret db))

(defn selection
  "The selection of the open text editor, in the text's own positions: {:object-id :anchor
  :focus}, each a [block-id offset]. The editor writes it as the DOM's selection moves
  (set-selection), and reads it back wherever it acts on the selection; the DOM's is
  placed from ::caret. Original: the selection of editor.core (positions in the nodes)."
  [db]
  (::selection db))

(flow/reg-sub ::selection (fn [db _] (::selection db)))

(defn set-selection
  "Takes `anchor` and `focus` as the selection of editor `object-id`; the db as it was
  when they are the same already. A selection in another editor than the last one
  forgets the caret the last edit left there (::caret): it is in that other text, and an
  edit here that moves nothing (a Backspace at the start) would take the caret there."
  [db object-id anchor focus]
  (let [cur (::selection db)]
    (if (and (= (:object-id cur) object-id) (= (:anchor cur) anchor) (= (:focus cur) focus))
      db
      (cond-> (assoc db ::selection {:object-id object-id :anchor anchor :focus focus})
        (not= (:object-id cur) object-id) (dissoc ::caret)))))

(defn pending
  "The selection an edit left in editor `editor-id` that the DOM hasn't been given yet: a
  [block-id offset] or {:anchor :focus}. It is what the editor reads as its selection until
  the edit is rendered and the DOM's is placed from it."
  [db editor-id]
  (get-in db [::pending editor-id]))

(defn set-pending
  "Makes `selection` the one waiting to be placed in editor `editor-id` (nil: none waits)."
  [db editor-id selection]
  (cond
    (= selection (pending db editor-id)) db
    (nil? selection) (update db ::pending dissoc editor-id)
    :else (assoc-in db [::pending editor-id] selection)))

(defn clear-selection
  "Forgets the selection of editor `object-id` (it closed), unless another editor has one now."
  [db object-id]
  (if (= object-id (:object-id (::selection db))) (dissoc db ::selection) db))

(def ^:private mark-order [:b :i :s :code :highlight])

(defn marks-for
  "The marks typed text takes at `pos`: those toggled there (::pending-marks,
  set by toggle-wrap-selection), else those of the text before it; in an
  empty block, the marks of all of the object's text (its :marks, as a
  saved default style leaves them)."
  [db o [id off :as pos]]
  (let [{p :pos marks :marks} (::pending-marks db)
        content (block-content o id)]
    (cond (= p pos) marks
          (empty? (nodes/text content)) (filterv (set (get-in o [:data :marks])) mark-order)
          :else (nodes/marks-at content off))))

(defn marks-at-pos [o [id off]] (nodes/marks-at (block-content o id) off))

(defn update-content
  "Saves the edited object `o` (changed by a plugin or the editor's own
  content update), leaving the marks to type with."
  [db vk o]
  (dissoc (save-object db vk o) ::pending-marks))

(defn selection-blocks
  "The text from `start` to `end` (in order) as blocks to paste:
  [{:tag :indent :checked? :leaves}], each with its block's kind (the first gives it to the block
  it is pasted at the start of, as any pasted block does). Original: the editor's copy, which
  keeps the blocks' hiccup, the first block's tag too."
  [o start end]
  (let [blocks (sorted-blocks o)
        i (block-index blocks (first start))
        j (block-index blocks (first end))]
    (vec (for [k (range i (inc j))
               :let [[id block] (nth blocks k)
                     leaves (nodes/leaves (:content block))
                     from (if (= k i) (second start) 0)
                     to (if (= k j) (second end) (count (nodes/text (:content block))))
                     [_ after] (nodes/split-leaves leaves from)
                     [kept _] (nodes/split-leaves (nodes/leaves (nodes/build after)) (- to from))]]
           (cond-> {:leaves (vec kept)}
             true (assoc :tag (:tag block :p) :indent (:indent block 0)
                         :quote-level (:quote-level block 0) :callout-level (:callout-level block 0))
             (= :checklist (:tag block)) (assoc :checked? (boolean (:checked? block))))))))

(defn set-caret
  "Where the caret goes once the edit is rendered: a position, or
  {:anchor :focus}."
  [db caret]
  (assoc db ::caret caret))

(declare atomic-tags)

(def ^:private block-shortcuts
  "What typed at the start of a doc's block turns it into a block of another
  kind: a pattern of the text before the caret, and what the block becomes.
  Original: the markdown shortcuts of editor.markdown-shortcuts.model (N2b)."
  [[#"^(-\s)*\[([xX ]?)\] $" (fn [[_ _ x]] {:tag :checklist :checked? (contains? #{"x" "X"} x)})]
   [#"^_ $" (constantly {:tag :checklist :checked? false})]
   [#"^[*-] $" (constantly {:tag :ul})]
   [#"^0*(\d{1,2})\. $" (constantly {:tag :ol})]
   [#"^```$" (constantly {:tag :code-block})]
   [#"^# $" (constantly {:tag :h1})]
   [#"^## $" (constantly {:tag :h2})]
   [#"^###+ $" (constantly {:tag :h3})]
   [#"^(?:--|—)-$" (constantly {:tag :divider :deco :line})]
   [#"^\*\*\*$" (constantly {:tag :divider :deco :diamonds})]
   [#"^(>+) $" (fn [[_ q]] {:quote (count q)})]])

(defn- shortcuts?
  "Whether the editor of `o` takes the markdown shortcuts: a doc, and the text of a board object
  (not a table's cell, a wireframe component's or a frame's name). Original: the markdown-shortcuts
  plugin of the doc and board editors."
  [o]
  (let [t (get-in o [:data :object-type])]
    (and t (not= :comment t) (not= :fresh-table t) (not= :frame t) (not= :code t)
         (not (str/starts-with? (name t) "w-")))))

(defn- block-shortcut
  "What the text `text` typed at `pos` ([block-id offset]) of a doc makes of
  its block, when the block's text before the caret is then a shortcut
  ({:tag … :quote …}, with :length of the shortcut's text). Original: O2b."
  [o [id off] text]
  (let [block (get-in o [:data :content id])
        before (str (subs (nodes/text (:content block)) 0 off) text)]
    (when (and (shortcuts? o)
               (not (#{:title :code-block} (:tag block)))
               (not (atomic-tags (:tag block)))
               (<= (count before) 10))
      (some (fn [[re f]]
              (when-let [m (re-matches re before)]
                (let [r (f (if (string? m) [m] m))]
                  ;; (Already a block of that kind: nothing to do. A board object's text has no
                  ;; quotes or dividers.)
                  (when-not (or (and (:tag r) (= (:tag r) (:tag block :p)) (not= :checklist (:tag r)))
                                (and (not= :page (get-in o [:data :object-type]))
                                     (or (:quote r) (= :divider (:tag r)))))
                    (assoc r :length (count before))))))
            block-shortcuts))))

(defn- apply-shortcut
  "Turns the block at `start` into the block `shortcut` (block-shortcut) makes
  of it, the shortcut's text gone. The text typed is a step of the history of
  its own, and so is the change. Original: the markdown-shortcuts hook (Shd)."
  [db vk o [id off :as start] text {:keys [tag checked? deco quote length]}]
  (let [typed (insert-at o start text (marks-for db o start))
        db (-> (before-edit db o text [start start])
               (save-object vk typed)
               (reg-checkpoint (:item-id o)))
        o (object db vk (:item-id o))
        after-text (nodes/delete-range (block-content o id) 0 length)
        db (before-edit db o nil [[id (+ off (count text))] [id (+ off (count text))]])
        block (-> (get-in o [:data :content id])
                  (assoc :content after-text)
                  (cond-> tag (assoc :tag tag)
                          quote (update :quote-level (fnil + 0) quote)
                          (#{:h1 :h2 :h3 :code-block :divider} tag) (assoc :indent 0)
                          (= :code-block tag) (assoc :syntax :auto)
                          (= :checklist tag) (assoc :checked? (boolean checked?))
                          (not= :checklist tag) (dissoc :checked?)
                          deco (assoc :deco deco)))
        o (assoc-in o [:data :content id] block)
        ;; A divider takes the block's place; the text after the caret goes on in a paragraph after it.
        [o caret] (if (= :divider tag)
                    (let [new-id (random-uuid)
                          o (split-at (assoc-in o [:data :content id :content] []) [id 0] new-id)]
                      [(-> o
                           (assoc-in [:data :content new-id :tag] :p)
                           (assoc-in [:data :content new-id :content] after-text)
                           (update-in [:data :content new-id] dissoc :deco))
                       [new-id 0]])
                    [o [id 0]])]
    (-> (save-object db vk o)
        (reg-checkpoint (:item-id o))
        (dissoc ::pending-marks)
        (assoc ::caret caret))))

(def ^:private symbol-replacements
  "What the text just typed becomes in a doc: arrows, a dash, signs.
  Original: the markdown shortcuts' replacements (T2b)."
  {"←>" "↔" "!=" "≠" "<->" "↔" "<=" "≤" "—>" "⟶" "-->" "⟶" "<-" "←" "==>" "⟹" ">=" "≥" "--" "—"
   "->" "→" "=>" "⇒" "<--" "⟵" "←-" "⟵"})

(def ^:private symbol-re
  "The end of a text that spells a symbol (the longest first), or a size (\"2 x 3\", U2b)."
  (js/RegExp. (str "(?:"
                   (str/join "|" (map #(str/replace % #"[!*+?=<>\-]" (fn [c] (str "\\" c)))
                                      (sort-by (comp - count) (keys symbol-replacements))))
                   "|(\\d+) x (\\d))$")))

(defn- replace-symbol
  "The text before the caret `pos` of a doc with the symbol its end spells put
  in (\"->\" becomes an arrow), a step of the history of its own; `db` as it
  is when there is none. Not in code. Original: the replacements of the
  markdown-shortcuts hook (Z2b)."
  [db vk object-id [id off :as pos]]
  (let [o (object db vk object-id)
        block (get-in o [:data :content id])
        text (nodes/text (:content block))
        tail (subs text (max 0 (- off 24)) off)
        m (when (and (shortcuts? o) (not (:draft-id vk)) block (not= :code-block (:tag block))
                     (not-any? #(= :code (nodes/mark-key %)) (marks-at-pos o pos)))
            (.exec symbol-re tail))]
    (if-not m
      db
      (let [found (aget m 0)
            by (or (get symbol-replacements found) (str (aget m 1) " × " (aget m 2)))
            from (- off (count found))
            marks (marks-at-pos o [id (inc from)])
            db (-> (reg-checkpoint db object-id) (before-edit o nil [pos pos]))
            o (-> o
                  (update-in [:data :content id :content] nodes/delete-range from off)
                  (insert-at [id from] by marks))]
        (-> (save-object db vk o)
            (reg-checkpoint object-id)
            (assoc ::caret [id (+ from (count by))]))))))

(def ^:private inline-shortcuts
  "The delimiter typed around text that marks it. Original: X2b."
  {"*" :b "_" :i "`" :code "~" :s})

(defn- inline-shortcut
  "When `typed` (a delimiter, just typed before the caret `pos` of a doc)
  closes one typed before it (\"*bold*\", \"`code`\"), the text between them
  marked and the delimiters gone, a step of the history of its own; nil
  otherwise. The opening delimiter is the first one to the left, after a
  non-word character or at the block's start, not doubled, and the text
  marked doesn't end with a space. Original: the inline shortcuts of the
  markdown-shortcuts hook (Z2b, R2b, S2b)."
  [db vk object-id [id off] typed]
  (when-let [mark (and (not (:draft-id vk)) (get inline-shortcuts typed))]
    (let [o (object db vk object-id)
          block (get-in o [:data :content id])
          text (nodes/text (:content block))
          close (dec off)
          before (when (pos? close) (subs text (dec close) close))
          open (when (and before (not (re-find #"\s" before)) (not= typed before))
                 (loop [j (dec close)]
                   (cond (neg? j) nil
                         (= typed (subs text j (inc j)))
                         ;; (Not doubled on its left either: "**b**" stays as it is.)
                         (when (or (zero? j) (and (re-find #"\W" (subs text (dec j) j)) (not= typed (subs text (dec j) j)))) j)
                         :else (recur (dec j)))))]
      (when (and open (shortcuts? o) (not= :code-block (:tag block))
                 (not-any? #(= :code (nodes/mark-key %)) (marks-at-pos o [id close])))
        (let [content (-> (:content block)
                          (nodes/delete-range close off)
                          (nodes/delete-range open (inc open))
                          (nodes/set-mark open (dec close) mark true))
              db (-> (reg-checkpoint db object-id) (before-edit o nil [[id off] [id off]]))
              end [id (dec close)]]
          (-> (save-object db vk (assoc-in o [:data :content id :content] content))
              (reg-checkpoint object-id)
              ;; What is typed next isn't marked.
              (assoc ::pending-marks {:pos end :marks (filterv #(not= mark (nodes/mark-key %))
                                                               (nodes/marks-at content (dec close)))})
              (assoc ::caret end)))))))

(def atomic-tags
  "The blocks that are not text: a picture, a file, a card, a divider, an embed, a table."
  #{:divider :image :attachment :nest :embed :table})

(defn- type-after-atomic
  "Text typed with the caret on a block that is not text (a divider, a picture…): a paragraph of
  it after that block, with the caret at its end. Original: the reference types into a new
  paragraph after the divider the caret is on."
  [db vk o [id _] text]
  (let [blocks (sorted-blocks o)
        i (block-index blocks id)
        idx (str-index/key-between (:idx (val (nth blocks i))) (some-> (nth blocks (inc i) nil) val :idx))
        new-id (random-uuid)
        b (get-in o [:data :content id])
        db (before-edit db o text [[id 0] [id 0]])
        o (assoc-in o [:data :content new-id] (cond-> {:tag :p :idx idx :content [text] :indent 0}
                                                  (:quote-level b) (assoc :quote-level (:quote-level b))))]
    (-> (save-object db vk o)
        (dissoc ::pending-marks)
        (assoc ::caret [new-id (count text)]))))

(defn insert-replacement-text!
  "Replaces the selection from `anchor` to `focus` with `text` (a soft
  return when \"\\n\"). The plugins may take the text over first (a
  delimiter typed over a selection wraps it) and see what was inserted
  (a quote typed becomes a curly one). Original: insert-replacement-text!
  (Uhg), the transform-keyboard-input and on-insert-nodes-at-focus hooks."
  [db vk object-id anchor focus text]
  (if-let [o (object db vk object-id)]
    (if (and (= anchor focus) (vector? anchor) (not= "\n" text)
             (atomic-tags (get-in o [:data :content (first anchor) :tag])))
      (type-after-atomic db vk o anchor text)
    (if-let [shortcut (when (= anchor focus) (block-shortcut o anchor text))]
      (apply-shortcut db vk o anchor text shortcut)
    (let [{handled :db :keys [handled?]}
          (hooks/run hooks/transform-keyboard-input {:db db :text text} object-id vk anchor focus)]
      (if handled?
        handled
        (let [[start end] (ordered o anchor focus)
              marks (marks-for db o start)
              db (cond-> db (and (:file-id vk) (not (:page? vk)) (not (:draft-id vk))) (bar-freeze/freeze (:file-id vk)))
              db (before-edit db o (if (= "\n" text) :shift-enter text) [anchor focus])
              o (-> o (delete-between start end) (insert-at start text marks))
              db (-> (save-object db vk o)
                     (dissoc ::pending-marks)
                     (assoc ::caret [(first start) (+ (second start) (count text))]))
              caret [(first start) (+ (second start) (count text))]
              db (or (inline-shortcut db vk object-id caret text)
                     (replace-symbol db vk object-id caret))]
          (hooks/run hooks/on-insert-nodes-at-focus-hook db object-id vk text))))))
    db))

(flow/reg-event ::insert-replacement-text! insert-replacement-text!)

(defn- insert-leaves
  "`o` with `leaves` inserted at `pos` (their marks inside `marks`)."
  [o [id off] leaves marks]
  (update-in o [:data :content id :content]
             (fn [c]
               (let [[before after] (nodes/split-leaves (nodes/leaves (or c [])) off)]
                 (nodes/build (concat before (map #(update % :marks (fn [ms] (into (vec marks) ms))) leaves) after))))))

(defn- retag-block
  "Block `id` of `o` as the pasted block `block` ({:tag :indent :checked? :quote-level})
  makes it. Original: the merge-block op's PPk (Tyb)."
  [o id {:keys [tag indent checked?] :as block}]
  (update-in o [:data :content id]
             #(cond-> (merge (assoc % :tag tag :indent (or indent 0)) (select-keys block [:quote-level :callout-level :syntax]))
                (= :checklist tag) (assoc :checked? (boolean checked?))
                (not= :checklist tag) (dissoc :checked?))))

(defn insert-blocks!
  "Replaces the selection with `blocks` ([{:tag :indent :checked? :leaves}]):
  the first one's text goes in at the selection, the others follow as
  blocks of their own. A block without a :tag continues the block it
  follows. The first block gives the block at the selection its kind when
  the selection is at the block's start and the kind is a list's.
  Original: the markdown paste of paste-text (p0b) and the ops of a
  pasted HTML (merge-block, insert-block)."
  [db vk object-id anchor focus blocks]
  (if-let [o (object db vk object-id)]
    (let [[start end] (ordered o anchor focus)
          marks (marks-for db o start)
          db (before-edit db o :paste [anchor focus])
          [first-block & more] blocks
          len #(reduce + (map (comp count :text) %))
          o (-> (delete-between o start end) (insert-leaves start (:leaves first-block) marks))
          ;; At the start of a block, the first pasted block gives it its kind (not to a picture,
          ;; a divider…). Original: the merge-block op (set-block-attrs where the caret is at the
          ;; block's start, switchable-block?).
          own (get-in o [:data :content (first start) :tag] :p)
          o (cond-> o
              (and (zero? (second start)) (:tag first-block) (not= :title own)
                   (not (atomic-tags own)) (not (atomic-tags (:tag first-block))))
              (retag-block (first start) first-block))
          [o pos] (reduce (fn [[o [id off]] {:keys [tag indent checked? leaves] :as block}]
                            (let [new-id (random-uuid)
                                  o (-> (split-at o [id off] new-id)
                                        (update-in [:data :content new-id]
                                                   #(if tag
                                                      ;; A new block of its own: only what the pasted block has.
                                                      (cond-> (merge (dissoc % :indent :checked? :quote-level :callout-level)
                                                                     (select-keys block [:tag :indent :quote-level :callout-level :syntax]))
                                                        (= :checklist tag) (assoc :checked? (boolean checked?)))
                                                      %))
                                        (insert-leaves [new-id 0] leaves []))]
                              [o [new-id (len leaves)]]))
                          [o [(first start) (+ (second start) (len (:leaves first-block)))]]
                          more)]
      (-> (save-object db vk o) (dissoc ::pending-marks) (assoc ::caret pos)))
    db))

(defn toggle-checked
  "Checks the checklist items `block-ids` of doc `page-id` (unchecks them,
  when the first is checked), and the items nested under each. A step of the
  history of its own. Original: editor.list-blocks.state/toggle-checked (Nui, e2b)."
  [db page-id block-ids]
  (let [vk {:file-id page-id :page? true}]
    (if-let [o (object db vk page-id)]
      (let [blocks (sorted-blocks o)
            checked? (not (get-in o [:data :content (first block-ids) :checked?]))
            under (fn [id]
                    (let [i (block-index blocks id)
                          level (get-in o [:data :content id :indent] 0)]
                      (cons id (map key (take-while #(> (:indent (val %) 0) level) (subvec blocks (inc i)))))))
            ids (filter #(= :checklist (get-in o [:data :content % :tag])) (distinct (mapcat under block-ids)))
            sel (let [{:keys [object-id anchor focus]} (::selection db)] (when (= object-id page-id) [anchor focus]))]
        (if (seq ids)
          (-> (reg-checkpoint db page-id)
              (before-edit o nil sel)
              (save-object vk (reduce #(assoc-in %1 [:data :content %2 :checked?] checked?) o ids))
              (reg-checkpoint page-id))
          db))
      db)))

(flow/reg-event ::toggle-checked toggle-checked)

(defn toggle-collapsed
  "Collapses or expands the toggle list item `block-id` of a doc page: the
  blocks under it are hidden meanwhile."
  [db page-id block-id]
  (if-let [o (some-> (page/editable db page-id) (assoc-in [:data :object-type] :page))]
    (let [o (update-in o [:data :content block-id :collapsed?] not)]
      (page/save db (update o :data dissoc :object-type)))
    db))

(defn insert-text-blocks!
  "Replaces the selection with `text`, a paragraph per line (pasting plain
  text). Original: paste-plain-text (QKd)."
  [db vk object-id anchor focus text]
  (insert-blocks! db vk object-id anchor focus
                  (for [line (str/split (str/replace text #"\r\n?" "\n") #"\n" -1)]
                    {:tag :p :indent 0 :quote-level 0 :callout-level 0 :leaves (if (seq line) [{:text line :marks []}] [])})))

(defn- atomic-neighbour
  "The id of the atomic block `direction` (:backward, :forward) of the caret at
  `pos`, when it is at that edge of its block."
  [o [id off] direction]
  (let [blocks (sorted-blocks o)
        i (block-index blocks id)
        j (if (= :backward direction) (dec i) (inc i))
        [nid nb] (nth blocks j nil)]
    (when (and nid (pos? (count blocks)) (>= j 0)
               (atomic-tags (:tag nb))
               (not (atomic-tags (get-in o [:data :content id :tag])))
               (if (= :backward direction) (zero? off) (= off (count (nodes/text (block-content o id))))))
      nid)))

(defn- backspace-block
  "What Backspace at the start of block `id` of a doc does other than
  joining it to the block before: `o` changed, or nil to join them. A list
  item or toggle becomes a paragraph, the first line of a code block too; an
  indented block comes a level out; the first block of a quote or callout
  leaves it; a heading after an empty paragraph takes its place.
  Original: backspace-block (Qhd, FXb, U1b, lud and the code block's)."
  [o id]
  (let [blocks (sorted-blocks o)
        i (block-index blocks id)
        block (get-in o [:data :content id])
        prev (when (pos? i) (val (nth blocks (dec i))))
        prev-id (when (pos? i) (key (nth blocks (dec i))))
        tag (:tag block :p)
        level #(get % %2 0)
        set-block #(assoc-in o [:data :content id] %)]
    (cond
      (= :title tag) nil
      (#{:ul :ol :checklist :togglelist} tag)
      (set-block (-> block (assoc :tag :p) (dissoc :checked? :collapsed?)))
      (= :code-block tag)
      (when-not (= :code-block (:tag prev))
        (set-block (-> block (assoc :tag :p) (dissoc :syntax :line-numbers?))))
      (pos? (level block :indent)) (set-block (update block :indent dec))
      (and (#{:h1 :h2 :h3} tag) prev (= :p (:tag prev :p)) (empty? (nodes/text (:content prev)))
           (= (level prev :quote-level) (level block :quote-level))
           (= (level prev :callout-level) (level block :callout-level)))
      (update-in o [:data :content] dissoc prev-id)
      (> (level block :quote-level) (level prev :quote-level))
      (set-block (update block :quote-level dec))
      (> (level block :callout-level) (level prev :callout-level))
      (set-block (update block :callout-level dec)))))

(defn delete
  "Deletes the selection from `anchor` to `focus`, or, when it is
  collapsed, the character (`unit` :word: the word) before it (`direction`
  :backward) or after it (:forward); at a block's edge the blocks join,
  unless the block changes instead (backspace-block). Original: delete (Vhg)."
  [db vk object-id anchor focus direction unit]
  (if-let [o (object db vk object-id)]
    (if-let [changed (when (and (= anchor focus) (= :backward direction) (zero? (second anchor))
                                (= :page (get-in o [:data :object-type])))
                       (backspace-block o (first anchor)))]
      (-> (before-edit db o :delete [anchor focus])
          (save-object vk changed)
          (dissoc ::pending-marks)
          (assoc ::caret anchor))
    (if-let [neighbour (when (= anchor focus) (atomic-neighbour o anchor direction))]
      ;; At the edge of a block next to a picture, card or divider: it goes, not joined.
      (-> (before-edit db o :delete [anchor focus])
          (save-object vk (update-in o [:data :content] dissoc neighbour))
          (dissoc ::pending-marks)
          (assoc ::caret anchor))
    (let [[start end] (if (= anchor focus)
                        (if (= :forward direction)
                          [anchor (next-pos o anchor unit)]
                          [(prev-pos o anchor unit) anchor])
                        (ordered o anchor focus))]
      (if (= start end)
        db
        (-> (before-edit db o :delete [anchor focus])
            (save-object vk (delete-between o start end))
            (dissoc ::pending-marks)
            (assoc ::caret start))))))
    db))

(flow/reg-event ::delete delete)

(defn insert-paragraph!
  "Replaces the selection from `anchor` to `focus` with a block break; the
  new block's id is `new-id`."
  [db vk object-id anchor focus new-id]
  (if-let [o (object db vk object-id)]
    (let [[start end] (ordered o anchor focus)
          [id _] start
          block (get-in o [:data :content id])
          db (before-edit db o :enter [anchor focus])]
      (if-let [prev-id (when (and (= start end) (= :code-block (:tag block)) (empty? (nodes/text (:content block))))
                         (let [blocks (sorted-blocks o)
                               i (block-index blocks id)
                               [prev-id prev] (when (pos? i) (nth blocks (dec i)))
                               [_ next-block] (get blocks (inc i))]
                           (when (and (= :code-block (:tag prev)) (empty? (nodes/text (:content prev)))
                                      (not= :code-block (:tag next-block)))
                             prev-id)))]
        ;; Enter on the second empty line at the end of a code block leaves it: the two
        ;; lines are a paragraph after it. Original: the code block's split (keep-empty?).
        (-> (save-object db vk (-> o
                                   (update-in [:data :content] dissoc id)
                                   (update-in [:data :content prev-id] #(-> % (assoc :tag :p) (dissoc :syntax :line-numbers?)))))
            (dissoc ::pending-marks)
            (assoc ::caret [prev-id 0]))
      (if (and (= start end) (#{:ul :ol :checklist} (:tag block)) (empty? (nodes/text (:content block))))
        ;; Enter on an empty list item takes it a level out, or out of the list.
        (-> (save-object db vk (update-in o [:data :content id]
                                          #(if (pos? (:indent % 0)) (update % :indent dec) (assoc % :tag :p))))
            (assoc ::caret start))
      (if (and (= start end) (zero? (second start)) (#{:h1 :h2 :h3} (:tag block))
               (seq (nodes/text (:content block))))
        ;; Enter at the start of a heading puts an empty paragraph before it. Original: the
        ;; headings' split (mud).
        (let [blocks (sorted-blocks o)
              prev-idx (some-> (get blocks (dec (block-index blocks id))) val :idx)]
          (-> (save-object db vk (assoc-in o [:data :content new-id]
                                           (cond-> {:tag :p :idx (str-index/key-between prev-idx (:idx block)) :content []}
                                             (pos? (:quote-level block 0)) (assoc :quote-level (:quote-level block))
                                             (pos? (:callout-level block 0)) (assoc :callout-level (:callout-level block)))))
              (dissoc ::pending-marks)
              (assoc ::caret start)))
        (-> (save-object db vk (-> (delete-between o start end) (split-at start new-id)))
            (dissoc ::pending-marks)
            (assoc ::caret [new-id 0]))))))
    db))
