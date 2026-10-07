(ns board.template.state
  "Templates in the board toolbar. Original: the :add-template pri-tool (main.js:491325)
  and hYf (whether templates can be inserted)."
  (:require [app.root.state :as root]
            [board.clipboard.state :as clipboard]
            [board.state.access]
            [board.tool.state :as tool]
            [board.viewport.state :as viewport]
            [common.shortcut :as shortcut]
            [geom.rect :as rect]
            [items.state :as items]
            [items.state.select]
            [template.state :as template]
            [template.state.importer :as importer]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :add-template [k]
  {:key k :type :add-template :icon :template-20 :tooltip "Template" :shortcut [(shortcut/key-label "defmod") (shortcut/key-label "alt") "T"]})

(defn- open-board-vk [db]
  (flow/sub db :board.viewport.state/backup-file-viewport-key))

;; Original: hYf. Templates are inserted into a board you can edit, and not
;; into a template itself.
(flow/reg-sub ::show-pri-tool?
              (fn [db]
                (let [vk (open-board-vk db)]
                  (boolean (and (:file-id vk)
                                (flow/sub db :board.state.access/readwrite? vk)
                                (not (flow/sub db ::template/is-template? (:file-id vk))))))))

;; The template browser: the saved templates, each used for a new board or
;; inserted into the open one. Its view is template.views.
(defn open-browser
  "Opens the template browser. `opts`: :source (where from, for tracking),
  :file-id (the file templates go into) and :template-id (a template to
  preview). Original: kYf."
  [db opts]
  (root/set-modal-view db ::template-dialog (assoc opts :viewport-key (open-board-vk db))))

(flow/reg-event ::open-template-dialog
                ;; The Template tool: the templates go into the open board. Original: PYg.
                ;; With :location-id (a tabbed folder's From template), Use makes the board there.
                (fn [db & [{:keys [location-id]}]]
                  (open-browser db (if location-id
                                     {:source :new-from-template :parent-id location-id}
                                     {:source :import-board-toolbar :file-id (:file-id (open-board-vk db))}))))

(flow/reg-event ::open-doc-template-dialog
                ;; The slash menu's Template item: the templates for docs.
                (fn [db & _] (root/set-modal-view db ::doc-template-dialog {})))

(defn- overlaps?
  "Whether two rects share more than an edge. Original: uZa."
  [a b]
  (not (or (>= (rect/left a) (rect/right b)) (<= (rect/right a) (rect/left b))
           (>= (rect/top a) (rect/bottom b)) (<= (rect/bottom a) (rect/top b)))))

(defn- placement
  "Where the top left of the imported objects (of bounds `bounds`) goes: in the
  middle of the view, or, when that lies over the board's content (with 80 around
  it), below it. Original: NYg."
  [db vk bounds]
  (let [visible (flow/sub db :board.viewport.state/visible-canvas-rect vk)
        content (rect/bounding-rect
                 (keep #(get-in % [:data :rect])
                       (filter #(and (= :object (:item-type %)) (not (:deleted %)))
                               (vals (get-in db [:items (:file-id vk) :woc :items])))))
        content (when content (rect/outset content {:left 80 :top 80 :right 80 :bottom 80}))
        centered {:x (+ (rect/left visible) (/ (- (:width visible) (:width bounds)) 2))
                  :y (+ (rect/top visible) (/ (- (:height visible) (:height bounds)) 2))}
        centered (if (and content (overlaps? (merge bounds centered) content))
                   (assoc centered :y (rect/bottom content))
                   centered)]
    centered))

(defmethod importer/import-content :board
  [db file children {:keys [fit?]}]
  (let [vk (open-board-vk db)
        objects (filter #(= :object (:item-type %)) children)
        ;; A table's head and rows are items of the template of their own.
        table-items (filterv #(#{:tb-head :tb-row} (:item-type %)) children)
        bounds (rect/bounding-rect (map #(get-in % [:data :rect]) objects))]
    (if (and (seq objects) bounds (= (:file-id vk) (:item-id file)) (flow/sub db :board.state.access/readwrite? vk))
      ;; The new board's view fits what came in; an open board's shows it. Original: nLc, E0c.
      (-> (clipboard/paste-objects db vk {:objects (vec objects) :table-items table-items :copy-id (str (random-uuid))
                                          :to-pos (placement db vk bounds)})
          (cond-> fit? (viewport/zoom-to-content vk)
                  (not fit?) (viewport/scroll-selected-objects-into-view vk)))
      db)))
