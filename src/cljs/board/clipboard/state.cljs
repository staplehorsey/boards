(ns board.clipboard.state
  "Copying objects within a board. Original: board.clipboard.state
  (duplicate-selected-objects ymf, paste-objects Vlf/Slf; main.js:270458-270850).
  Copy, cut and paste go through the system clipboard: the copied objects
  travel in its HTML as transit (qGg, rGg) and paste back at a step from
  where they were, a step further on each repeated paste, or in the middle
  of the view when that would be out of sight (Slf).
  Text pastes as a text object, a block per line read as markdown, in the
  middle of the view (Ylf). Paste as Plain text puts the text where the
  menu was opened.
  TODO(port): the other paste-as options, pasting rich text (HTML), a URL
  as a link object, images and other apps' content, pasting into selected
  objects (wmf), theme color remapping, attachment
  limits, frames and groups taking the copies (target-parent-id), placing
  copies that would land out of view (g6f), the duplication step of a
  repeated duplicate (duplication-prev-bounds), connectors copied with only
  one end copied."
  (:require [board.table.model :as table-model]
            [app.snackbar.state :as snackbar]
            [app.transit :as transit]
            [clojure.string]
            [editor.core.model.nodes :as nodes]
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [board.connector.model :as connector]
            [board.input.state]
            [board.movable.state.add :as movable-add]
            [board.object.render :as render]
            [board.object.model.default-style :as default-style]
            [board.placeholder.state :as placeholder]
            [board.text.layout :as text-layout]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [goog.string :as gstring]
            [board.object.state.add :as object-add]
            [board.object.state.upd :as upd]
            [board.object.state.move :as move]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [common.clipboard.state]
            [items.state]
            [items.url]
            [red.router]
            [workspace.state.get]
            [red.hooks :as hooks]
            [uni.core.str-index :as str-index]
            [theme.state]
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
      (update-in [:data :rect] #(-> % (update :x + (:x delta)) (update :y + (:y delta))))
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
        ;; Cards get task items of their own (see board.plan.task.state).
        (hooks/apply-hooks ::did-add-copies copies file-id))))

(defn- snap
  "Rounds to whole board units: the original snaps (pPc) with the grid of no
  viewport, which is 1."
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

(defn duplicate-selected-objects
  "Copies the selected objects a step down and right, and selects the
  copies. Original: ymf."
  [db vk]
  (let [top (copyable-objects db vk)
        objects (with-nested db (:file-id vk) top)]
    (if (seq top)
      (let [ids (into {} (map (fn [o] [(:item-id o) (random-uuid)])) objects)
            delta (if (some #(offset-when-pasting? (get-in % [:data :object-type])) top)
                    (beside-delta db (:file-id vk) (rect/bounding-rect (map #(get-in % [:data :rect]) top))
                                  (flow/sub db ::viewport/visible-canvas-rect vk))
                    duplicate-step)
            copies (map #(copy-object % ids delta) objects)
            db (-> (add-copies (selection/unselect-objects db vk) copies (table-items-of db (:file-id vk) objects) (:file-id vk))
                   (reroute-copies (:file-id vk) copies))]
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

(def ^:private payload-attr "data-boards-objects")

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

(defn copy-payload
  "What copying the selection puts on the clipboard: {:objects :html :text},
  nil with nothing to copy or while text is edited. Original: qGg."
  [db vk]
  (let [top (copyable-objects db vk)]
    (when (and (seq top) (not (flow/sub db :board.input.state/input-active?)))
      (let [objects (vec (with-nested db (:file-id vk) top))
            table-items (table-items-of db (:file-id vk) objects)
            data (transit/write {:objects objects :table-items table-items :copy-id (str (random-uuid)) :file-id (:file-id vk)})]
        {:objects objects
         :html (str "<span " payload-attr "=\"" (gstring/htmlEscape data) "\"></span>")
         :text (not-empty (apply str (interpose "\n\n" (remove empty? (map object-text top)))))}))))

(defn read-payload
  "The objects (and copy id) in clipboard `html`, if it came from a board."
  [html]
  (when-let [[_ data] (and html (re-find (re-pattern (str payload-attr "=\"([^\"]*)\"")) html))]
    (try (transit/read (gstring/unescapeEntities data)) (catch :default _ nil))))

(defn- top-level
  "The objects not nested in another of `objects`."
  [objects]
  (let [ids (set (map :item-id objects))]
    (remove #(ids (get-in % [:data :parent-object-id])) objects)))

(defn paste-objects
  "Adds copies of `objects` and selects them: a step down and right of the
  originals, or of the last paste of the same copy, or in the middle of the
  view when that would be out of sight. Original: Vlf / Slf."
  [db vk {:keys [objects copy-id to-pos table-items]}]
  (let [file-id (:file-id vk)
        objects (remove :deleted objects)
        top (top-level objects)
        bounds (rect/bounding-rect (map #(get-in % [:data :rect]) top))]
    (if-not bounds
      db
      (let [visible (flow/sub db ::viewport/visible-canvas-rect vk)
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
                    (and (not to-pos) (some #(offset-when-pasting? (get-in % [:data :object-type])) top))
                    (beside-delta db file-id bounds visible)
                    ;; Pasted at a spot (the board menu's Paste): its top left there.
                    to-pos {:x (- (:x to-pos) (:x bounds)) :y (- (:y to-pos) (:y bounds))}
                    (or (nil? visible) (rect/intersects? (rect/translate bounds step) visible))
                    step
                    :else
                    {:x (- (snap (+ (:x visible) (/ (- (:width visible) (:width bounds)) 2))) (:x bounds))
                     :y (- (snap (+ (:y visible) (/ (- (:height visible) (:height bounds)) 2))) (:y bounds))})
            ids (into {} (map (fn [o] [(:item-id o) (random-uuid)])) objects)
            copies (map #(-> (copy-object % ids delta) (assoc :parent-id file-id)) objects)
            db (-> (add-copies (selection/unselect-objects db vk) copies table-items file-id)
                   (reroute-copies file-id copies))
            new-top (set (map (comp ids :item-id) top))]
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

(defn paste-text
  "Adds `text` as a text object, its top left at `pos` or the middle of the
  view, and selects it. Original: Ylf (with slf, Xlf; the new object isn't
  measured yet when it is centred there, so its top left lands on the
  middle), and fmf at a spot."
  [db vk text & [pos]]
  (let [file-id (:file-id vk)
        ctx (placeholder/render-context db file-id)
        center (flow/sub db ::viewport/visible-canvas-center vk)
        at (or pos {:x (snap (:x center)) :y (snap (:y center))})
        o (-> (movable-add/new-object db {:type :text} file-id)
              (assoc-in [:data :content] (text-blocks text))
              (assoc-in [:data :rect :x] (:x at))
              (assoc-in [:data :rect :y] (:y at))
              (render/render-object ctx))
        db (object-add/add-object db o)]
    (-> (selection/select-object db vk (get-in db [:items file-id :woc :items (:item-id o)]))
        (undo/reg-checkpoint))))

;; Board objects on the clipboard paste as objects, other text as a text
;; object (through zQ).
(hooks/add-hook :common.clipboard.state/paste ::paste-objects
                (fn [db vk {:keys [html text pos]}]
                  ;; Selected cells of a table take the paste themselves (board.table.clipboard).
                  (if (let [ids (selection/selected-object-ids db vk)]
                        (and (= 1 (count ids)) (get-in db [table-model/selection-key (first ids)])))
                    db
                  (if-let [payload (read-payload html)]
                    (paste-objects db vk (assoc payload :to-pos pos))
                    (if (and (string? text) (not (clojure.string/blank? text)))
                      (paste-text db vk text pos)
                      db)))))

(defmethod common.clipboard.state/paste-as-option [:board :plain-text] [_]
  ;; Original: the [:board :plain-text] xQ method, with Fmf.
  {:title "Plain text" :icon :paste-as-plain-text-20
   :can-paste-as? (fn [{:keys [text html]} {:keys [type]}]
                    (and (= :board type) (string? text) (not (clojure.string/blank? text))
                         (not (read-payload html))))
   :handler (fn [db {:keys [text]} {:keys [viewport-key pos]}]
              (paste-text db viewport-key text pos))})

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

(flow/reg-sub ::can-copy-link-to-object?
              ;; Whether a single object is selected. Original: zmf.
              some? (fn [vk] [:board.selection.state/single-selected-object vk]))
