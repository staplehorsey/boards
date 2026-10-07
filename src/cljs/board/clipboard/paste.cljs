(ns board.clipboard.paste
  "Pasting into a board what the clipboard holds besides the board's own
  objects: a link, a table, the text of a page with its tables and pictures,
  and plain text; into the one object selected (its text is replaced); and
  Paste as, the other forms the clipboard's content can take. Original:
  osd's :board method (main.js:472367-472446) with rmf, omf, fmf, tmf and Vkf
  (main.js:255758, 270784, 270810); the paste-as options (xQ methods)."
  (:require [app.snackbar.state :as snackbar]
            [board.attachment.state :as attachment]
            [board.clipboard.data :as data]
            [board.clipboard.excalidraw :as excalidraw]
            [board.clipboard.state :as state]
            [board.input.state :as input]
            [board.link.state.add :as link-add]
            [board.mermaid.import :as mermaid-import]
            [board.movable.state.add :as movable-add]
            [board.object.model :as object-model]
            [board.object.render :as render]
            [board.object.state.add :as object-add]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.simple-note.state :as simple-note]
            [board.simple-note.state :as simple-note]
            [board.state.access]
            [board.table.model :as table-model]
            [board.text.layout :as layout]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [clojure.string :as str]
            [common.clipboard.state :as clipboard]
            [editor.core.model.nodes :as nodes]
            [red.hooks :as hooks]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def ^:private gap "The room between pasted pieces. Original: the 12 of omf." 12)

(defn- snap [v] (js/Math.round v))

(defn blocks->content
  "The content of a text object made of `blocks` ([{:tag :indent :checked?
  :leaves}]). Original: LD."
  [blocks]
  (if (empty? blocks)
    (movable-add/block)
    (second (reduce (fn [[prev out] {:keys [tag indent checked? leaves]}]
                      (let [k (str-index/key-between prev nil)
                            tag (or tag :p)]
                        [k (assoc out (random-uuid)
                                  (cond-> {:tag tag :idx k :content (nodes/build leaves)}
                                    (pos? (or indent 0)) (assoc :indent indent)
                                    (= :checklist tag) (assoc :checked? (boolean checked?))))]))
                    [nil {}] blocks))))

(defn- bottom-left
  "Where the next piece goes under `object`. Original: wYa, with the gap."
  [object]
  (let [{:keys [x y height]} (get-in object [:data :rect])]
    {:x x :y (+ y height gap)}))

;; ---------------------------------------------------------------------------
;; Text

(defn- add-text
  "Adds a text object of `blocks` with its top left at `at`: [db object]. Original: fmf."
  [db file-id blocks at]
  (let [ctx (placeholder/render-context db file-id)
        o (-> (movable-add/new-object db {:type :text} file-id)
              (assoc-in [:data :content] (blocks->content blocks))
              (assoc-in [:data :rect :x] (:x at))
              (assoc-in [:data :rect :y] (:y at))
              (render/render-object ctx))
        db (object-add/add-object db o)]
    [db (get-in db [:items file-id :woc :items (:item-id o)])]))

;; ---------------------------------------------------------------------------
;; Tables

(defn- cell-content [cell]
  (when (seq (:blocks cell)) (blocks->content (:blocks cell))))

(defn- column-widths
  "A column is as wide as its widest line of text, within 94 and 300. Original: the
  table's column sizes (Rkf, JRc)."
  [rows n-cols]
  (let [{:keys [font px]} {:font 18 :px 12}]
    (vec (for [c (range n-cols)]
           (let [w (reduce max 0 (for [row rows
                                       :let [cell (nth row c nil)]
                                       block (:blocks cell)
                                       line (str/split-lines (apply str (map :text (:leaves block))))]
                                   (layout/measure line font)))]
             (-> (+ w (* 2 px)) js/Math.ceil (max table-model/column-width) (min 300)))))))

(defn- add-table
  "Adds a table of `table` ({:rows [[cell]] :header?}) with its top left at `at`:
  [db object]. Original: Vkf with Rkf."
  [db file-id {:keys [rows header?]} at]
  (let [n-cols (apply max 1 (map count rows))
        n-rows (count rows)
        col-ids (table-model/new-ids n-cols)
        row-ids (table-model/new-ids n-rows)
        widths (column-widths rows n-cols)
        heights (vec (repeat n-rows table-model/cell-height))
        [xs width] (table-model/positions widths)
        [ys height] (table-model/positions heights)
        object (-> (movable-add/new-object db {:type :fresh-table} file-id)
                   (update :data dissoc :adding?)
                   (update :data assoc
                           :cols (zipmap col-ids (map (fn [x w] {:x x :width w}) xs widths))
                           :rows (zipmap row-ids (map (fn [y h] {:y y :height h}) ys heights))
                           :rect {:x (:x at) :y (:y at) :width width :height height}))
        items (table-model/new-items object file-id)
        items (mapv (fn [item]
                      (if (= :tb-row (:item-type item))
                        (let [r (.indexOf ^js row-ids (:item-id item))]
                          (assoc-in item [:data :cells]
                                    (into {} (for [[c col-id] (map-indexed vector col-ids)
                                                   :let [content (cell-content (get-in rows [r c]))]
                                                   :when content]
                                               [col-id (cond-> {:blocks content :marks #{}}
                                                         (get-in rows [r c :align]) (assoc :align (get-in rows [r c :align])))]))))
                        (cond-> item
                          (= :tb-head (:item-type item))
                          (assoc-in [:data :head-style] {:deco (if (or header? (nil? header?)) :outline :hide)}))))
                    items)
        db (reduce upd/update-object (object-add/add-object db object) items)
        o (get-in db [:items file-id :woc :items (:item-id object)])
        o (render/render-object o (placeholder/render-context db file-id))
        db (upd/update-object db o)]
    [db o]))

;; ---------------------------------------------------------------------------
;; Pictures

(defn- file-name [src]
  (or (some-> (re-find #"([^/?#]+)(?:[?#].*)?$" src) second not-empty) "image"))

(defn- add-image!
  "Fetches the picture at `src` and adds it to the board as a file. Original:
  nmf with gVe."
  [vk src at]
  (-> (js/fetch src)
      (.then (fn [^js r] (if (.-ok r) (.blob r) (throw (js/Error. "no image")))))
      (.then (fn [^js blob]
               (let [type (or (not-empty (.-type blob)) "image/png")
                     f (js/File. #js [blob] (file-name src) #js {:type type})]
                 (flow/dispatch :board.attachment.state/add-file {:file f :pos at :viewport-key vk}))))
      (.catch (fn [_]
                (flow/dispatch :app.snackbar.state/show-warning
                               {:title "Couldn't paste selection" :description "The picture couldn't be loaded."})))))

;; ---------------------------------------------------------------------------
;; Adding pieces

(defn- add-pieces
  "Adds the `pieces` ({:type :blocks :blocks} {:type :table :table} {:type :image :src})
  one under the other from `at`, and selects what was added. Original: omf."
  [db vk pieces at]
  (let [file-id (:file-id vk)
        [db ids _]
        (reduce (fn [[db ids at] {:keys [type] :as piece}]
                  (case type
                    :blocks (let [[db o] (add-text db file-id (:blocks piece) at)]
                              [db (conj ids (:item-id o)) (bottom-left o)])
                    :table (let [[db o] (add-table db file-id (:table piece) at)]
                             [db (conj ids (:item-id o)) (bottom-left o)])
                    :image (do (add-image! vk (:src piece) at)
                               [db ids (update at :y + 120 gap)])
                    [db ids at]))
                [db [] at] pieces)]
    (if (seq ids)
      (-> (selection/set-selected-object-ids (selection/unselect-objects db vk) vk (set ids))
          (undo/reg-checkpoint :operation :undo/paste))
      db)))

(defn- start-at
  "Where the first piece goes: the spot given or the middle of the view. Original: F of osd."
  [db vk pos]
  (let [c (or pos (flow/sub db ::viewport/visible-canvas-center vk))]
    {:x (snap (:x c)) :y (snap (:y c))}))

(defn- add-link
  [db vk url pos]
  (link-add/add-link db vk url :pos (when pos (start-at db vk pos))))

;; ---------------------------------------------------------------------------
;; Into the selected object

(defn- editable-text-object? [object]
  (and object (not (:deleted object)) (object-model/supports-text? object)
       (not (get-in object [:data :locked]))
       (contains? (:data object) :content)))

(defn- paste-into-selected
  "With one object selected, plain text replaces the object's text and starts
  editing it with all of it selected; with several, it replaces the text of each
  of them. Original: wmf with umf and vmf (Flf makes the blocks)."
  [db vk {:keys [text]}]
  (let [objects (filter editable-text-object? (flow/sub db :board.selection.state/selected-objects vk))
        blocks (data/plain-blocks text)]
    (when (and (seq objects) blocks)
      (let [ctx (placeholder/render-context db (:file-id vk))
            db (reduce (fn [db o]
                         (upd/update-object db (render/render-object (assoc-in o [:data :content] (blocks->content blocks)) ctx)))
                       db objects)]
        (-> (if (= 1 (count objects))
              (input/set-input-object-id db (:item-id (first objects)) vk :force? true :autoselect :all)
              db)
            (undo/reg-checkpoint :operation :undo/paste))))))

;; ---------------------------------------------------------------------------
;; The paste

(declare paste*)

(defn paste
  "Pastes what the clipboard holds that is not the board's own objects. Original:
  the :board paste-handler (osd)."
  [db vk {:keys [html text pos files] :as clipboard-data}]
  (if (or (not (flow/sub db :board.state.access/readwrite? vk))
          ;; Selected cells of a table take the paste themselves (board.table.clipboard).
          (let [ids (flow/sub db :board.selection.state/selected-object-ids vk)]
            (and (= 1 (count ids)) (get-in db [table-model/selection-key (first ids)]))))
    db
    (paste* db vk clipboard-data)))

(defn- paste*
  [db vk {:keys [html text pos files]}]
  (let [text (some-> text str/trim not-empty)
        html (some-> html str/trim not-empty)
        table (data/text-table text)
        markdown? (data/markdown? text)
        payload? (some? (state/read-payload html))
        ;; One object selected: the text goes into it (unless the clipboard has more than text).
        drawing (when (and (not (or (seq files) payload? table)) (excalidraw/excalidraw? text))
                  (excalidraw/convert db vk text))
        mermaid (when (not (or (seq files) payload? table))
                  (mermaid-import/paste db vk text (flow/sub db ::viewport/visible-canvas-center vk)))
        into-selected (when (and (not (seq files)) (not payload?) (not (data/url? text)) (not table))
                        (paste-into-selected db vk {:text text}))]
    (cond
      ;; Files go in as attachments (board.attachment.state); a board's own objects
      ;; are board.clipboard.state's.
      (or (seq files) payload?) db

      into-selected into-selected

      ;; A drawing copied in Excalidraw.
      drawing (state/paste-objects db vk (assoc drawing :center? true))

      table
      (add-pieces db vk [{:type :table :table table}] (start-at db vk pos))

      (and html (not markdown?)
           (or (data/html-has? html :table) (data/html-has? html :image))
           (some #(#{:table :image} (:type %)) (data/html-items html)))
      (add-pieces db vk (data/html-items html) (start-at db vk pos))

      ;; Text starting with graph or flowchart and a direction is a Mermaid flowchart.
      mermaid mermaid

      (data/url? text)
      (add-link db vk text pos)

      (data/text-blocks text)
      (add-pieces db vk [{:type :blocks :blocks (data/text-blocks text)}] (start-at db vk pos))

      :else db)))

;; The paste hook of the board, beside the board objects' (board.clipboard.state).
(hooks/add-hook :common.clipboard.state/paste ::paste
                (fn [db vk data]
                  (if (map? vk) (paste db vk data) db)))

;; ---------------------------------------------------------------------------
;; Paste as

(defn- board-ctx? [{:keys [type]}] (= :board type))

(defn- clip-text [{:keys [text]}] (some-> text str/trim not-empty))

(defn- paste-pieces
  [db {:keys [viewport-key pos]} pieces]
  (undo/reg-checkpoint (add-pieces db viewport-key pieces (start-at db viewport-key pos))))

(defmethod clipboard/paste-as-option [:board :markdown] [_]
  ;; Original: the [:board :markdown] method, with Emf.
  {:title "Markdown" :icon :markdown-20
   :can-paste-as? (fn [clip ctx] (and (board-ctx? ctx) (data/markdown? (clip-text clip))))
   :handler (fn [db clip ctx]
              (if-let [blocks (data/markdown-blocks (clip-text clip))]
                (paste-pieces db ctx [{:type :blocks :blocks blocks}])
                db))})

;; Plain text is a paragraph a line, as it is (Fmf with smf).
(defmethod clipboard/paste-as-option [:board :plain-text] [_]
  {:title "Plain text" :icon :paste-as-plain-text-20
   :can-paste-as? (fn [clip ctx] (and (board-ctx? ctx) (some? (clip-text clip))))
   :handler (fn [db clip ctx]
              (paste-pieces db ctx [{:type :blocks :blocks (data/lines-blocks (clip-text clip))}]))})

(defmethod clipboard/paste-as-option [:board :bullet-list] [_]
  ;; Original: ulf and vlf: every line becomes a bullet.
  {:title "Bulleted list" :icon :text-list-unordered-two-tone-20
   :can-paste-as? (fn [clip ctx]
                    (let [blocks (data/plain-blocks (clip-text clip))]
                      (and (board-ctx? ctx) (> (count blocks) 1) (not (every? #(= :ul (:tag %)) blocks)))))
   :handler (fn [db clip ctx]
              (paste-pieces db ctx [{:type :blocks :blocks (mapv #(assoc % :tag :ul) (data/plain-blocks (clip-text clip)))}]))})

(defn- forest
  "`blocks` as a tree by their indentation: [{:block :children}]. From `max-level`
  on a block holds no others. Original: S4b."
  [blocks max-level]
  (loop [bs blocks out []]
    (if-let [b (first bs)]
      (let [level (:indent b 0)
            leaf? (and max-level (>= level max-level))
            [kids more] (if leaf? [[] (rest bs)] (split-with #(> (:indent % 0) level) (rest bs)))]
        (recur more (conj out {:block b :children (forest kids (if leaf? 0 max-level))})))
      out)))

(defn- plain [block] (-> block (assoc :tag :p) (dissoc :indent :checked?)))

(defn- sticky-notes
  "A sticky note for each top level line, its indented lines in it. Original: M3d."
  [db {:keys [viewport-key pos]} text]
  (let [file-id (:file-id viewport-key)
        nodes (forest (data/plain-blocks text) 1)
        center (start-at db viewport-key pos)
        ctx (placeholder/render-context db file-id)
        [db ids]
        (reduce (fn [[db ids] [i {:keys [block children]}]]
                  (let [note (-> (simple-note/new-note db file-id {})
                                 (assoc-in [:data :content] (blocks->content (into [(plain block)] (map (comp plain :block) children))))
                                 (render/render-object ctx))
                        {:keys [width height]} (get-in note [:data :rect])
                        note (-> note
                                 (assoc-in [:data :rect :x] (snap (+ (- (:x center) (/ width 2)) (* i (+ width gap)))))
                                 (assoc-in [:data :rect :y] (snap (- (:y center) (/ height 2)))))]
                    [(object-add/add-object db note) (conj ids (:item-id note))]))
                [db []] (map-indexed vector nodes))]
    (-> (selection/set-selected-object-ids (selection/unselect-objects db viewport-key) viewport-key (set ids))
        (undo/reg-checkpoint :operation :undo/paste))))

(defmethod clipboard/paste-as-option :simple-note [_]
  {:title "Sticky notes" :icon :obj-stack-20
   :can-paste-as? (fn [clip ctx] (and (board-ctx? ctx) (> (count (data/plain-blocks (clip-text clip))) 1)))
   :handler (fn [db clip ctx] (sticky-notes db ctx (clip-text clip)))})

(defmethod clipboard/paste-as-option :fresh-table [_]
  ;; Original: Wkf and Xkf: the text as a spreadsheet's (a row a line when it has no tabs).
  {:title "Table" :icon :table-select-20
   :can-paste-as? (fn [clip ctx] (and (board-ctx? ctx) (some? (clip-text clip))))
   :handler (fn [db clip ctx]
              (paste-pieces db ctx [{:type :table :table (data/loose-table (clip-text clip))}]))})
