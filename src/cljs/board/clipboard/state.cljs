(ns board.clipboard.state
  "Copying objects within a board. Original: board.clipboard.state
  (duplicate-selected-objects ymf, paste-objects Vlf/Slf; main.js:270458-270850).
  Copy, cut and paste go through the system clipboard: the copied objects
  travel in its HTML as transit (qGg, rGg) and paste back at a step from
  where they were, a step further on each repeated paste, or in the middle
  of the view when that would be out of sight (Slf).
  A paste of the copied objects goes into the one section selected or the
  group entered, takes the colors the objects were drawn in into the board's
  theme (EHb), and marks files over the plan's size limit as removed (Nlf).
  A duplicate of duplicates that were moved repeats the move (dupl-prev-bounds).
  What else the clipboard holds (text, tables, links, pictures) is
  board.clipboard.paste's; what other apps copied (Miro, Excalidraw, ...) is
  board.clipboard.apps', which pastes it as objects of another origin (external-origin?:
  in the middle of the view the first time)."
  (:require [board.table.model :as table-model]
            [app.snackbar.state :as snackbar]
            [app.transit :as transit]
            [clojure.string]
            [cljs.reader :as reader]
            [geom.paper :as paper]
            [editor.core.model.nodes :as nodes]
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [board.connector.model :as connector]
            [board.grid.state :as grid]
            [board.group.object.state]
            [board.guides.model :as guides]
            [board.input.state]
            [board.object.model :as object-model]
            [board.object.render :as render]
            [board.object.model.default-style :as default-style]
            [board.placeholder.state :as placeholder]
            [board.text.layout :as text-layout]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [goog.string :as gstring]
            [board.object.state.add :as object-add]
            [board.object.state.upd :as upd]
            [board.object.model.move :as move-model]
            [board.object.state.move :as move]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [common.clipboard.state]
            [items.state]
            [items.url]
            [items.url.opts]
            [red.router]
            [workspace.state.get]
            [red.hooks :as hooks]
            [uni.core.str-index :as str-index]
            [theme.state :as theme]
            [uni.flow :as flow]))

(def ^:private duplicate-step
  "How far a copy lands from its object. Original: Rlf."
  {:x 24 :y 24})

(defn- copy-object
  "`object` with a new id (its blocks keep theirs), moved by `delta`, on top."
  [object ids delta]
  (-> object
      (assoc :item-id (ids (:item-id object)))
      (dissoc :created :deleted)
      ;; Copies go on top.
      (update :data dissoc :order)
      ;; A connector's path and points move with it (those of a free one are its own), an annotation's arrow
      ;; and a stroke's path too.
      (as-> o (if (contains? #{:connector :w-annotation :freehand} (get-in o [:data :object-type]))
                (move-model/translate-object o delta)
                (update-in o [:data :rect] #(-> % (update :x + (:x delta)) (update :y + (:y delta))))))
      (cond-> (get-in object [:data :parent-object-id])
        (update-in [:data :parent-object-id] #(get ids % %)))
      ;; A copied connector joins the copies of what it joined (if copied).
      (cond-> (get-in object [:data :from-id]) (update-in [:data :from-id] #(get ids % %)))
      (cond-> (get-in object [:data :to-id]) (update-in [:data :to-id] #(get ids % %)))))

(defn- table-items-of
  "The head and row items of the tables among `objects`, in board `file-id`."
  [db file-id objects]
  (let [heads (set (keep #(when (= :fresh-table (get-in % [:data :object-type])) (get-in % [:data :head-id])) objects))
        all (vals (get-in db [:items file-id :woc :items]))]
    (vec (filter #(and (not (:deleted %))
                       (or (and (= :tb-head (:item-type %)) (heads (:item-id %)))
                           (and (= :tb-row (:item-type %)) (heads (get-in % [:data :head-id])))))
                 all))))

(defn- remap-table
  "A copy of table object `table` with a head, columns and rows of its own,
  and the copies of its head and row items out of `items` (those of the table
  copied) for board `file-id`: [table' items']."
  [table items file-id]
  (let [head-id (get-in table [:data :head-id])
        head' (random-uuid)
        mine (filter #(or (= head-id (:item-id %)) (= head-id (get-in % [:data :head-id]))) items)
        col-ids (keys (get-in table [:data :cols]))
        row-ids (keys (get-in table [:data :rows]))
        col-map (zipmap col-ids (repeatedly random-uuid))
        row-map (zipmap row-ids (repeatedly random-uuid))
        rename (fn [m ids] (into {} (map (fn [[k v]] [(get ids k k) v])) m))
        table' (-> table
                   (assoc-in [:data :head-id] head')
                   (update-in [:data :cols] rename col-map)
                   (update-in [:data :rows] rename row-map)
                   (cond-> (get-in table [:data :cells])
                     (update-in [:data :cells] (fn [cells] (into {} (map (fn [[[r c] v]] [[(get row-map r r) (get col-map c c)] v])) cells))))
                   (update :data dissoc :edit-cell))
        item' (fn [item]
                (let [head? (= :tb-head (:item-type item))]
                  (-> item
                      (assoc :item-id (if head? head' (get row-map (:item-id item) (random-uuid)))
                             :parent-id file-id)
                      (dissoc :deleted)
                      (cond-> head? (update-in [:data :cols] rename col-map))
                      (cond-> (not head?) (assoc-in [:data :head-id] head'))
                      (cond-> (get-in item [:data :cells]) (update-in [:data :cells] rename col-map)))))]
    [table' (mapv item' mine)]))

(defn- remap-tables
  "`copies` with each table given a head, columns and rows of its own:
  [copies' new-items]."
  [copies items file-id]
  (reduce (fn [[out extra] c]
            (if (= :fresh-table (get-in c [:data :object-type]))
              (let [[c' its] (remap-table c items file-id)] [(conj out c') (into extra its)])
              [(conj out c) extra]))
          [[] []] copies))

(defn- add-copies
  "Adds `copies` to the board with the new head and row items of copied tables."
  [db copies items file-id]
  (let [[copies extra] (remap-tables copies items file-id)]
    (-> (reduce upd/update-object (reduce object-add/add-object db copies) extra)
        ;; A table another app copied has no cells yet: they are laid out now its rows are there.
        (as-> db (reduce (fn [db c]
                           (if (and (= :fresh-table (get-in c [:data :object-type])) (empty? (get-in c [:data :cells])))
                             (let [o (get-in db [:items file-id :woc :items (:item-id c)])
                                   cols (get-in c [:data :cols])
                                   ;; As wide as its columns, whatever rect it was drawn in.
                                   [_ width] (table-model/positions (mapv #(get-in cols [% :width]) (table-model/ordered-ids cols :x)))
                                   o (-> o (assoc-in [:data :cols] cols) (assoc-in [:data :rect :width] width))]
                               ;; The rect is then rounded up to a whole unit, the columns as they are.
                               (upd/update-object db (-> (render/render-object o (placeholder/render-context db file-id))
                                                         (update-in [:data :rect :width] js/Math.ceil))))
                             db))
                         db copies))
        ;; Cards get task items of their own (see board.plan.task.state).
        (hooks/apply-hooks ::did-add-copies copies file-id))))

(defn- snap
  "Rounds to whole board units."
  [v]
  (js/Math.round v))

(def ^:private offset-when-pasting?
  "The types whose copies land beside the originals, clear of other objects, and
  not a step down and right. Original: offset-when-pasting? (Qlf)."
  #{:frame :stack :note :task})

(def ^:private beside-gap "Original: Ilf." 48)

(defn- beside-delta
  "How far to move `bounds` (the copies' bounding rect) to lie to the right of
  where it is (a gap on), or in the middle of the view when it is out of sight;
  then to the right of whatever lies in the way. Original: Jlf."
  [db file-id bounds visible]
  (let [objects (remove :deleted (vals (get-in db [:items file-id :woc :items])))
        rects (keep #(when (get-in % [:data :rect]) (get-in % [:data :rect])) (filter #(= :object (:item-type %)) objects))
        start (if (or (nil? visible) (rect/intersects? bounds visible))
                (rect/translate bounds {:x (+ (:width bounds) beside-gap) :y 0})
                {:x (snap (+ (:x visible) (/ (- (:width visible) (:width bounds)) 2)))
                 :y (snap (+ (:y visible) (/ (- (:height visible) (:height bounds)) 2)))
                 :width (:width bounds) :height (:height bounds)})]
    (loop [cand start n 0]
      (let [hit (filter #(rect/intersects? % cand) rects)]
        (if (and (seq hit) (< n 50))
          (recur (assoc cand :x (+ beside-gap (apply max (map #(+ (:x %) (:width %)) hit)))) (inc n))
          {:x (- (:x cand) (:x bounds)) :y (- (:y cand) (:y bounds))})))))

(defn- reroute-copies
  "Routes the copied connectors between the copies."
  [db file-id copies]
  (let [theme (flow/sub db :theme.state/theme file-id)
        lookup #(get-in db [:items file-id :woc :items %])]
    (reduce (fn [db c]
              (if (= :connector (get-in c [:data :object-type]))
                (upd/update-object db (connector/reroute (lookup (:item-id c)) lookup theme (connector/items-siblings (get-in db [:items file-id :woc :items]))))
                db))
            db copies)))

(defn- copyable-objects
  "The selected objects that can be copied. Original: copyable-objects (wlf)."
  [db vk]
  (filter #(and % (not (:deleted %)) (get-in % [:data :rect]))
          (flow/sub db ::selection/selected-objects vk)))

(defn- with-nested
  "`top` and the objects nested (at any depth) in them."
  [db file-id top]
  (concat top (keep #(get-in db [:items file-id :woc :items %])
                    (move/descendant-ids db file-id (map :item-id top)))))

(defn- centered-delta
  "How far to move `bounds` to put it in the middle of `visible`, on the grid (of size
  `grid`). Original: g6f with pPc."
  [bounds visible grid]
  {:x (- (guides/round-to-grid (+ (:x visible) (/ (- (:width visible) (:width bounds)) 2)) grid) (:x bounds))
   :y (- (guides/round-to-grid (+ (:y visible) (/ (- (:height visible) (:height bounds)) 2)) grid) (:y bounds))})

(defn duplicate-selected-objects
  "Copies the selected objects a step down and right, and selects the
  copies. Duplicating copies that were moved since they were made repeats that
  move (dupl-prev-bounds: the copies of a duplicate are kept with where their
  originals were). Original: ymf, with Slf."
  [db vk]
  (let [top (copyable-objects db vk)
        objects (with-nested db (:file-id vk) top)]
    (if (seq top)
      (let [ids (into {} (map (fn [o] [(:item-id o) (random-uuid)])) objects)
            bounds (rect/bounding-rect (map #(get-in % [:data :rect]) objects))
            visible (flow/sub db ::viewport/visible-canvas-rect vk)
            prev (get-in db [::dupl-prev-bounds (set (keys ids))])
            delta (cond
                    prev {:x (- (:x bounds) (:x prev)) :y (- (:y bounds) (:y prev))}
                    (some #(offset-when-pasting? (get-in % [:data :object-type])) top)
                    (beside-delta db (:file-id vk) (rect/bounding-rect (map #(get-in % [:data :rect]) top)) visible)
                    (or (nil? visible) (rect/intersects? (rect/translate bounds duplicate-step) visible)) duplicate-step
                    :else (centered-delta bounds visible (flow/sub db ::grid/grid-size vk)))
            copies (map #(copy-object % ids delta) objects)
            db (-> (add-copies (selection/unselect-objects db vk) copies (table-items-of db (:file-id vk) objects) (:file-id vk))
                   (reroute-copies (:file-id vk) copies)
                   ;; Original: H9e.
                   (assoc ::dupl-prev-bounds {(set (vals ids)) bounds}))]
        ;; Undo goes back to the objects selected before.
        (-> (selection/set-selected-object-ids db vk (set (map (comp ids :item-id) top)))
            (undo/reg-checkpoint :operation :undo/duplicate :selected-object-ids (set (map :item-id top)))
            (viewport/scroll-selected-objects-into-view vk)))
      db)))

(flow/reg-event ::duplicate-selected-objects duplicate-selected-objects)

(defn duplicate-for-move
  "Copies the selected objects (and what is nested in them) where they are
  and selects the copies, to be dragged away. Original: I9e from an
  alt-drag or the Duplicate button. Like the original, a connector between
  copied objects is copied only when it is selected too (scenario 55)."
  [db vk]
  (let [top (copyable-objects db vk)
        file-id (:file-id vk)
        objects (with-nested db file-id top)]
    (if (seq top)
      (let [ids (into {} (map (fn [o] [(:item-id o) (random-uuid)])) objects)
            copies (map #(copy-object % ids {:x 0 :y 0}) objects)
            db (-> (add-copies db copies (table-items-of db file-id objects) file-id)
                   (reroute-copies file-id copies))]
        (selection/set-selected-object-ids db vk (set (map (comp ids :item-id) top))))
      db)))

;; ---------------------------------------------------------------------------
;; The system clipboard

(flow/reg-event ::save-copied-objects
                ;; Original: zlf.
                (fn [db objects] (assoc db ::copied-objects objects)))

(flow/reg-sub ::copied-objects?
              ;; Original: Blf.
              (fn [db _] (boolean (seq (::copied-objects db)))))

(defn paste-style
  "Gives the selected objects the style of the copied objects: of the last
  one of their kind, else the last one. Original: Wlf (with EGb)."
  [db vk]
  (let [copied (::copied-objects db)
        selected (flow/sub db ::selection/selected-objects vk)]
    (if (or (empty? copied) (empty? selected))
      db
      (let [by-kind (update-vals (group-by default-style/style-key copied) last)
            ctx (placeholder/render-context db (:file-id vk))
            db (reduce (fn [db o]
                         (let [source (or (get by-kind (default-style/style-key o)) (last copied))
                               style (dissoc (default-style/default-style-data source) :rect)]
                           (upd/update-object db (render/render-object (default-style/apply-default-style o style) ctx))))
                       db selected)]
        (flow/dispatch-next db :board.undo.state/reg-checkpoint)))))

(flow/reg-event ::paste-style paste-style)

(def ^:private payload-attr
  "The attribute of the clipboard html that holds the copied objects as EDN, as the original writes it
  (the table's cells use it too, board.table.clipboard). Original: data-whi-clipboard."
  "data-whi-clipboard")

(def ^:private old-payload-attr
  "What this app wrote before it took the original's: the same map as transit. Still read."
  "data-boards-objects")

(defn object-text
  "The plain text of `object`'s blocks. Original: pGg."
  [object]
  (->> (vals (or (not-empty (get-in object [:data :content]))
                 (when-let [t (not-empty (get-in object [:data :task-ref :title]))] {nil {:tag :p :content [t]}})))
       (sort-by (comp str :idx))
       (map text-layout/block-text)
       (remove empty?)
       (interpose "\n")
       (apply str)))

(defn- used-color-defs
  "The colors of `objects` as the board's theme defines them, for another board's
  theme to take. Original: nGg."
  [db file-id objects]
  (let [theme (flow/sub db :theme.state/theme file-id)]
    (into {} (for [k (distinct (keep #(get-in % [:data :style :color]) objects))
                   :let [c (get-in theme [:colors k])]
                   :when c]
               [k (dissoc c :name :deleted)]))))

(defn- remap-colors
  "`objects` with the colors in `mapping` replaced. Original: Tlf."
  [objects mapping]
  (if (empty? mapping)
    objects
    (map (fn [o]
           (if-let [k (get-in o [:data :style :color])]
             (assoc-in o [:data :style :color] (get mapping k k))
             o))
         objects)))

(defn copy-payload
  "What copying the selection puts on the clipboard: {:objects :html :text}, and
  the :image-id the picture of them is stored under (board.clipboard.image),
  nil with nothing to copy or while text is edited. Original: qGg."
  [db vk]
  (let [top (copyable-objects db vk)]
    (when (and (seq top) (not (flow/sub db :board.input.state/input-active?)))
      (let [objects (vec (with-nested db (:file-id vk) top))
            table-items (table-items-of db (:file-id vk) objects)
            color-defs (used-color-defs db (:file-id vk) objects)
            ;; As the original writes it: {:objects :items :copy-id :file-id :color-defs} printed as EDN.
            data (pr-str (cond-> {:objects objects :items (seq table-items) :copy-id (random-uuid) :file-id (:file-id vk)}
                           (seq color-defs) (assoc :color-defs color-defs)))]
        {:objects objects
         :file-id (:file-id vk)
         :image-id (random-uuid)
         :html (str "<span " payload-attr "=\"" (gstring/htmlEscape data) "\"></span>")
         :text (not-empty (apply str (interpose "\n\n" (remove empty? (map object-text top)))))}))))

(def ^:private edn-readers
  "The tags of the original's EDN: a path is `#paper` with its JSON, a date `#inst`."
  {'paper paper/from-json
   'inst (fn [s] (transit/parse-date-time (clojure.string/replace s "-00:00" "Z")))})

(defn- read-edn-payload [data]
  (try (let [m (reader/read-string {:readers edn-readers} (gstring/unescapeEntities data))]
         (when (and (map? m) (seq (:objects m)))
           (-> m (assoc :table-items (vec (:items m))) (dissoc :items))))
       (catch :default _ nil)))

(defn read-payload
  "The objects (and copy id) in clipboard `html`, if it came from a board: the original's EDN, or
  what this app wrote before it (transit)."
  [html]
  (when html
    (or (when-let [[_ data] (re-find (re-pattern (str payload-attr "=\"([^\"]*)\"")) html)]
          (read-edn-payload data))
        (when-let [[_ data] (re-find (re-pattern (str old-payload-attr "=\"([^\"]*)\"")) html)]
          (try (transit/read (gstring/unescapeEntities data)) (catch :default _ nil))))))

(defn- top-level
  "The objects not nested in another of `objects`."
  [objects]
  (let [ids (set (map :item-id objects))]
    (remove #(ids (get-in % [:data :parent-object-id])) objects)))

(defn- section? [o] (boolean (and o (= :frame (get-in o [:data :object-type])) (get-in o [:data :section]))))

(defn- the-only [coll] (when (= 1 (count coll)) (first coll)))

(defn- centered-in
  "How far to move `bounds` to put it in the middle of rect `target`. Original: Klf."
  [bounds target]
  {:x (- (+ (:x target) (/ (- (:width target) (:width bounds)) 2)) (:x bounds))
   :y (- (+ (:y target) (/ (- (:height target) (:height bounds)) 2)) (:y bounds))})

(defn- paste-section
  "The section pasted objects go into: the one section selected, unless
  sections are pasted or what is pasted is selected. Original: Slf's r."
  [db vk objects]
  (let [selected (flow/sub db ::selection/selected-objects vk)
        pasted-ids (set (map :item-id objects))]
    (when-not (or (some #(contains? pasted-ids (:item-id %)) selected) (some section? objects))
      (the-only (filter section? selected)))))

(defn- limit-attachments
  "Files copied from another board that are over the plan's size limit come
  as removed files. Original: Nlf (which also counts the pasted files against the
  plan's storage; this plan has no such limit)."
  [db file-id objects]
  (let [mib (get-in (flow/sub db :workspace.state.get/active-workspace) [:plan-features :attachment-size-limit])
        limit (when (number? mib) (* mib 1024 1024))]
    (if-not limit
      objects
      (map (fn [o]
             (let [a (get-in o [:data :attachment])]
               (if (and (= :attachment (get-in o [:data :object-type])) (not= file-id (:parent-id o))
                        (> (or (:file-size a) 0) limit))
                 (update-in o [:data :attachment] assoc :state :deleted :deleted-reason :attachment-size-limit)
                 o)))
           objects))))

(defn- overlaps?
  "Whether rects `a` and `b` share an area."
  [a b]
  (and a b (pos? (:width a)) (pos? (:height a)) (pos? (:width b)) (pos? (:height b))
       (< (:x a) (+ (:x b) (:width b))) (< (:x b) (+ (:x a) (:width a)))
       (< (:y a) (+ (:y b) (:height b))) (< (:y b) (+ (:y a) (:height a)))))

(defn- touches?
  "Whether rects `a` and `b` meet or share an area."
  [a b]
  (and a b
       (<= (:x a) (+ (:x b) (:width b))) (<= (:x b) (+ (:x a) (:width a)))
       (<= (:y a) (+ (:y b) (:height b))) (<= (:y b) (+ (:y a) (:height a)))))

(defn- adopt-by-overlap
  "`db` with each of the objects `ids` that lies in a frame of them (not a frame itself, nor a connector) put
  into the topmost frame in that one that it overlaps, as far down as there are such frames: the lane of a
  pool that a box is partly in, when the pool holds it. One that is nowhere near the frame it was put in lies
  where it lies. They are as big as they are drawn."
  [db file-id ids]
  (let [items (get-in db [:items file-id :woc :items])
        ;; What a shape holds lies in it: what was put in one and sticks out of it is left to lie where it lies.
        strays (filter (fn [o]
                         (let [p (get items (get-in o [:data :parent-object-id]))
                               r (get-in o [:data :rect]) pr (get-in p [:data :rect])]
                           (and p r pr
                                (not (contains? #{:frame :group :stack} (get-in p [:data :object-type])))
                                (not (contains? #{:connector :mindmap :group :note} (get-in o [:data :object-type])))
                                (not (and (<= (:x pr) (:x r)) (<= (:y pr) (:y r))
                                          (<= (+ (:x r) (:width r)) (+ (:x pr) (:width pr)))
                                          (<= (+ (:y r) (:height r)) (+ (:y pr) (:height pr))))))))
                       (keep items ids))
        db (reduce (fn [db o] (upd/update-object db (update o :data dissoc :parent-object-id))) db strays)
        items (get-in db [:items file-id :woc :items])
        objects (keep items ids)
        frame? #(= :frame (get-in % [:data :object-type]))
        frames (filter frame? objects)
        rect #(get-in % [:data :rect])
        parent #(get-in % [:data :parent-object-id])
        framed (set (map :item-id frames))]
    (if (empty? frames)
      db
      (reduce (fn [db c]
                (if (and (contains? framed (parent c)) (not (frame? c)) (not= :connector (get-in c [:data :object-type])))
                  (let [p (loop [p (parent c) depth 0]
                            (let [inner (last (filter #(and (= p (parent %)) (overlaps? (rect c) (rect %))) frames))]
                              (if (and inner (< depth 8)) (recur (:item-id inner) (inc depth)) p)))]
                    (if (= p (parent c)) db (upd/update-object db (assoc-in c [:data :parent-object-id] p))))
                  db))
              db objects))))

(defn paste-objects
  "Adds copies of `objects` and selects them: a step down and right of the
  originals, or of the last paste of the same copy, or in the middle of the
  view when that would be out of sight; in the middle of the one section
  selected, which takes them. Their parent is that section or the group
  entered; where they lie then gives them a parent. Original: Vlf / Slf with
  D9e."
  [db vk {:keys [objects copy-id to-pos table-items color-defs external-origin?]}]
  (let [file-id (:file-id vk)
        ;; The colors the objects were drawn in, which this board's theme may not have.
        [db mapping] (if (seq color-defs) (theme/adopt-colors db file-id color-defs) [db nil])
        objects (remap-colors (limit-attachments db file-id (remove :deleted objects)) mapping)
        top (top-level objects)
        ;; Of all the objects, what lies in another one too, each as far as it reaches (AHc of Nlf's objects).
        bounds (rect/bounding-rect (keep object-model/full-rect objects))]
    (if-not bounds
      db
      (let [visible (flow/sub db ::viewport/visible-canvas-rect vk)
            section (paste-section db vk objects)
            [last-id last-ids] (::last-paste-op db)
            last-bounds (when (= copy-id last-id)
                          (rect/bounding-rect (keep #(let [o (get-in db [:items file-id :woc :items %])]
                                                       (when-not (:deleted o) (get-in o [:data :rect])))
                                                    last-ids)))
            step (if last-bounds
                   {:x (+ (:x duplicate-step) (- (:x last-bounds) (:x bounds)))
                    :y (+ (:y duplicate-step) (- (:y last-bounds) (:y bounds)))}
                   duplicate-step)
            ;; Out of sight: the middle of the view, on the grid (g6f).
            delta (cond
                    ;; Pasted at a spot (the board menu's Paste): its top left there.
                    to-pos {:x (- (:x to-pos) (:x bounds)) :y (- (:y to-pos) (:y bounds))}
                    section (centered-in bounds (get-in section [:data :rect]))
                    ;; What another app copied goes in the middle of the view the first time.
                    (and external-origin? (nil? last-bounds))
                    (centered-delta bounds visible (flow/sub db ::grid/grid-size vk))
                    (some #(offset-when-pasting? (get-in % [:data :object-type])) top)
                    (beside-delta db file-id bounds visible)
                    (or (nil? visible) (rect/intersects? (rect/translate bounds step) visible))
                    step
                    :else
                    (centered-delta bounds visible (flow/sub db ::grid/grid-size vk)))
            ids (into {} (map (fn [o] [(:item-id o) (random-uuid)])) objects)
            parent (or (:item-id section) (flow/sub db :board.group.object.state/active-group-id vk))
            root-ids (set (map :item-id top))
            copies (map (fn [o]
                          (cond-> (-> (copy-object o ids delta) (assoc :parent-id file-id))
                            (contains? root-ids (:item-id o))
                            (update :data #(if parent (assoc % :parent-object-id parent) (dissoc % :parent-object-id)))))
                        objects)
            db (-> (add-copies (selection/unselect-objects db vk) copies table-items file-id)
                   (reroute-copies file-id copies))
            new-top (set (map (comp ids :item-id) top))
            ;; Where they lie gives them a parent unless they were put in one (kJ).
            db (if parent db (move/sync-parents db file-id new-top :adopt-only? true))
            db (adopt-by-overlap db file-id (map (comp ids :item-id) objects))]
        (-> (selection/set-selected-object-ids db vk new-top)
            ;; Original: save-paste-op (Mlf).
            (assoc ::last-paste-op [copy-id new-top])
            (undo/reg-checkpoint :operation :undo/paste))))))

(flow/reg-event ::paste-objects paste-objects)

(defn text-blocks
  "A block per line of `text`, read as markdown (marks, links, list and
  checklist items)."
  [text]
  (second (reduce (fn [[prev blocks] {:keys [tag checked? leaves]}]
                    (let [k (str-index/key-between prev nil)]
                      [k (assoc blocks (random-uuid)
                                (cond-> {:tag tag :idx k :content (nodes/build leaves)}
                                  (= :checklist tag) (assoc :checked? (boolean checked?))))]))
                  [nil {}] (mrkdwn/parse-blocks (clojure.string/trim-newline text)))))

;; Board objects on the clipboard paste as objects; the rest is board.clipboard.paste's.
(hooks/add-hook :common.clipboard.state/paste ::paste-objects
                (fn [db vk {:keys [html pos]}]
                  ;; Selected cells of a table take the paste themselves (board.table.clipboard).
                  (if (let [ids (selection/selected-object-ids db vk)]
                        (and (= 1 (count ids)) (get-in db [table-model/selection-key (first ids)])))
                    db
                    (if-let [payload (read-payload html)]
                      (paste-objects db vk (assoc payload :to-pos pos))
                      db))))

(defn copy-link-to-object
  "Writes the link to the single selected object's board to the clipboard.
  Original: Amf (the labeled url ignores the object id it is given)."
  [db vk]
  (if-let [o (flow/sub db :board.selection.state/single-selected-object vk)]
    (do (when-let [route (items.url/labeled-route (items.state/get-item db (:parent-id o))
                                                  {:workspace-key (flow/sub db :workspace.state.get/active-workspace-key)})]
          (some-> js/navigator .-clipboard (.writeText (str js/location.origin (red.router/path route)))))
        (snackbar/show-snackbar db {:title "Link copied to clipboard" :icon :check-square-outline-20
                                    :icon-color "oklch(73% 0.108778 184)"}))
    db))

(flow/reg-event ::copy-link-to-object copy-link-to-object)

(defn copy-link-to-position
  "Writes the link to the board's current view to the clipboard: the board's
  address and, after an @, the view rect (items.url.opts). Original: the Copy
  link to board position item (UIg: the board's url and the :vw option)."
  [db {:keys [file-id] :as vk}]
  (let [route (items.url/labeled-route (items.state/get-item db file-id)
                                       {:workspace-key (flow/sub db :workspace.state.get/active-workspace-key)})
        view (flow/sub db :board.viewport.state/visible-canvas-rect vk)
        opts (items.url.opts/encode {:vw (select-keys view [:x :y :width :height])})]
    (when route
      (some-> js/navigator .-clipboard
              (.writeText (str js/location.origin (red.router/path route) (when opts (str "@" opts))))))
    (snackbar/show-snackbar db {:title "Link copied to clipboard" :icon :check-square-outline-20
                                :icon-color "oklch(73% 0.108778 184)"})))

(flow/reg-event ::copy-link-to-position copy-link-to-position)

(flow/reg-sub ::can-copy-link-to-object?
              ;; Whether a single object is selected. Original: zmf.
              some? (fn [vk] [:board.selection.state/single-selected-object vk]))
