(ns board.template.state
  "Templates in the board toolbar. Original: the :add-template pri-tool (main.js:491325)
  and hYf (whether templates can be inserted)."
  (:require [app.root.state :as root]
            [board.clipboard.state :as clipboard]
            [board.state.access]
            [board.tool.state :as tool]
            [board.viewport.state]
            [common.shortcut :as shortcut]
            [items.state :as items]
            [items.state.select]
            [template.state :as template]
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
(flow/reg-event ::open-template-dialog
                ;; With :location-id (a tabbed folder's From template), Use makes the board there.
                (fn [db & [{:keys [location-id]}]]
                  (root/set-modal-view db ::template-dialog (cond-> {:viewport-key (open-board-vk db)}
                                                              location-id (assoc :location-id location-id)))))

(flow/reg-event ::open-doc-template-dialog
                ;; The slash menu's Template item: the templates for docs.
                (fn [db & _] (root/set-modal-view db ::doc-template-dialog {})))

(defn insert-template
  "Adds a copy of the objects of template `template-id` to the board of
  viewport `vk`, and closes the browser."
  [db template-id vk]
  (let [children (remove :deleted (vals (items/children db template-id)))
        objects (filter #(= :object (:item-type %)) children)
        ;; A table's head and rows are items of the template of their own.
        table-items (filterv #(#{:tb-head :tb-row} (:item-type %)) children)
        db (root/close-modal db)]
    (if (and (seq objects) vk (flow/sub db :board.state.access/readwrite? vk))
      (clipboard/paste-objects db vk {:objects (vec objects) :table-items table-items :copy-id (str (random-uuid))})
      db)))

(flow/reg-event ::insert-template insert-template)

(flow/reg-event ::use-template
                (fn [db template-id & [location-id]]
                  (-> (root/close-modal db)
                      (template/use-template template-id location-id))))
