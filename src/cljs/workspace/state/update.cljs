(ns workspace.state.update
  "Changing the active workspace: its name and its policy switches (the
  workspace's data: who may invite, file uploads, sharing outside the
  workspace), shown at once and kept by the server (workspace.update).
  Original: workspace.state.update (oG, pG, bgc, dgc; main.js:207829-207893)."
  (:require [app.api :as api]
            [items.state :as items]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn- deep-merge [a b]
  (if (and (map? a) (map? b)) (merge-with deep-merge a b) b))

(defn update-local-workspace
  "Merges `changes` ({:workspace-id :name :data}) into the user's copy of the
  workspace. Original: oG."
  [db {:keys [workspace-id name data]}]
  (update-in db [:user :workspaces]
             (fn [workspaces]
               (mapv #(cond-> %
                        (= workspace-id (:workspace-id %))
                        (-> (cond-> name (assoc :name name))
                            (update :data deep-merge data)))
                     workspaces))))

(flow/reg-event ::update-local-workspace update-local-workspace)

(flow/reg-event ::update-failed
                (fn [db workspace-id {:keys [body]}]
                  ;; The server's copy wins: read the account again.
                  (js/console.warn "workspace.update failed" (clj->js body))
                  (assoc db ::error {:workspace-id workspace-id :message (or (:message body) "Couldn't save the change.")})))

(flow/reg-sub ::error ::error)

(defn update-active-workspace
  "Changes the active workspace's name and/or data. Original: pG."
  [db {:keys [name data]}]
  (let [w (flow/sub db :workspace.state.get/active-workspace-id)]
    (-> (update-local-workspace (dissoc db ::error) {:workspace-id w :name name :data data})
        (api/request {:action "workspace.update" :params (cond-> {:workspace-id w} name (assoc :name name) data (assoc :data data))}
                     nil
                     #(flow/dispatch ::update-failed w %)))))

(flow/reg-event ::update-active-workspace update-active-workspace)

(flow/reg-event ::toggle-admin-only-invites
                ;; Original: bgc.
                (fn [db]
                  (let [admin-only? (= "admin" (flow/sub db :workspace.state.get/workspace-data [:allow-invites]))]
                    (update-active-workspace db {:data {:allow-invites (if admin-only? "all" "admin")}}))))

(flow/reg-event ::toggle-attachments
                ;; Original: dgc.
                (fn [db]
                  (let [on? (flow/sub db :workspace.state.get/attachments-enabled?)]
                    (update-active-workspace db {:data {:attachments {:enabled? (not on?)}}}))))

(flow/reg-event ::toggle-external-sharing
                ;; Whether boards may be shared with people outside the workspace (no
                ;; guests, no share links when prevented).
                (fn [db]
                  (let [prevented? (flow/sub db :workspace.state.get/workspace-data [:prevent-external-sharing?])]
                    (update-active-workspace db {:data {:prevent-external-sharing? (not prevented?)}}))))

;; ---------------------------------------------------------------------------
;; User offboarding: where departing members' Private files go.

(flow/reg-event ::set-offboarding
                ;; {:enabled? :parent-id}. Original: set-user-offboarding.
                (fn [db changes]
                  (let [current (or (flow/sub db :workspace.state.get/workspace-data [:user-offboarding]) {})
                        next (merge {:enabled? false :parent-id nil} current changes)]
                    (if (and (:enabled? next) (nil? (:parent-id next)))
                      (update-local-workspace db {:workspace-id (flow/sub db :workspace.state.get/active-workspace-id)
                                                  :data {:user-offboarding next}})
                      (update-active-workspace db {:data {:user-offboarding next}})))))

(defn- private-ids
  "The user's private section and everything under it."
  [db section-id]
  (let [all (items/all-items db)
        children (group-by :parent-id all)]
    (loop [todo [section-id] seen #{}]
      (if-let [id (first todo)]
        (recur (into (rest todo) (map :item-id (get children id))) (conj seen id))
        seen))))

(flow/reg-sub ::offboarding-folders
              ;; The sections and folders an offboarding folder may be: not in the user's
              ;; Private section, nor a private team's.
              (fn [db]
                (let [ws (flow/sub db :workspace.state.get/active-workspace)
                      private (private-ids db (:private-section-id ws))
                      by-id (into {} (map (juxt :item-id identity)) (items/all-items db))
                      label (fn label [item]
                              (let [t (let [d (:data item)] (or (:title d) (:name d) ""))
                                    t (if (and (= :section (:item-type item)) (= (:item-id item) (:shared-section-id ws))) (:name ws) t)
                                    parent (get by-id (:parent-id item))]
                                (if (and parent (#{:folder :section} (:item-type parent)))
                                  (str (label parent) " › " t)
                                  t)))]
                  (->> (items/all-items db)
                       (filter #(and (#{:section :folder} (:item-type %)) (not (:deleted %))
                                     (not (private (:item-id %)))
                                     (not (get-in % [:data :private?]))))
                       (map (fn [i] {:item-id (:item-id i) :label (label i)}))
                       (sort-by :label)))))
