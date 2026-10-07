(ns template.state
  "Templates: boards saved to be used again. Original: template.state
  (OOc is-template?, the Save as template command PAg).
  The original keeps templates in a shared library served by a templates
  service; here they are the user's own: a copy of a board flagged
  `:template?`, kept in a \"Templates\" folder of the workspace's Private
  section (made when the first one is saved)."
  (:require [app.snackbar.state :as snackbar]
            [app.transit :as transit]
            [file.model :as file]
            [items.model :as model]
            [items.state :as items]
            [items.state.ops :as ops]
            [items.state.select :as select]
            [items.state.ops.copy :as copy]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn template?
  "Whether `item` is a template."
  [item]
  (boolean (and item (get-in item [:data :template?]))))

(flow/reg-sub ::is-template?
              (fn [db file-id] (template? (items/get-item db file-id))))

(defn- private-section-id [db]
  (:private-section-id (flow/sub db :workspace.state.get/active-workspace)))

(defn- templates-folder [db]
  (some #(when (and (= :folder (:item-type %)) (get-in % [:data :templates-folder?]) (not (:deleted %))) %)
        (vals (items/children db (private-section-id db)))))

(defn library-folder
  "The folder the user's templates are kept in, if there is one yet."
  [db]
  (templates-folder db))

(flow/reg-sub ::recent-template-ids
              ;; The templates last used in the workspace, newest first. Original: zOc.
              (fn [db]
                (get-in (items/get-item db (:workspace-id (items/get-item db (select/item-id db)))) [:data :recent-templates])))

(flow/reg-sub ::templates
              ;; The saved templates: boards flagged as templates, not in the trash, by name.
              (fn [db]
                (->> (items/all-items db)
                     (filter #(and (= :file (:item-type %)) (template? %) (not (:deleted %)) (not (items/removed? %))))
                     (sort-by (comp str model/item-label)))))

(defn save-as-template
  "Saves a copy of board `item-id` as a template, in the Templates folder."
  [db item-id]
  (let [item (items/get-item db item-id)
        section-id (private-section-id db)
        section (items/get-item db section-id)]
    (if (and item section (= :board (file/file-type item)))
      (let [folder (or (templates-folder db)
                       {:item-id (random-uuid) :parent-id section-id :item-type :folder :created (transit/now)
                        :data {:name "Templates" :templates-folder? true} :access :readwrite :owned? (:owned? section)})
            db (if (items/get-item db (:item-id folder))
                 db
                 (-> (ops/upsert-item db folder) (items/init-items-parent folder)))]
        (-> (copy/copy-item db (assoc-in item [:data :template?] true) (:item-id folder))
            (snackbar/show-success {:title "Saved as a template"})))
      db)))

(flow/reg-event ::save-as-template save-as-template)

(defn default-parent-id
  "Where a new board from a template goes when the dialog was not given a place:
  the private section."
  [db]
  (private-section-id db))
