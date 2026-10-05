(ns workspace.state.members
  "Workspace members and member stats. Original: lTb/kTb/TTb/STb
  (main.js:199078-199240)."
  (:require [app.api :as api]
            [clojure.string :as str]
            [uni.flow :as flow]))

(flow/reg-sub ::members (fn [db workspace-id] (get-in db [:members workspace-id :members])))

(defn- normalized-names [{:keys [name first-name last-name email user-id]}]
  (let [lower #(some-> % str/lower-case)]
    {:user-id user-id :name (lower name) :first-name (lower first-name) :last-name (lower last-name) :email (lower email)}))

(def ^:private word-separators #"[\s@.\-_+]+")

(defn- doc-words [doc]
  (mapcat #(when % (remove empty? (str/split % word-separators))) (map doc [:name :first-name :last-name :email])))

(defn search
  "The member search index's documents (the members' normalized names, built
  when they load: hB with the :workspace-members domain) that match
  `query`: each word of it starts a word of the member's name or email.
  Those whose name starts with the query come first, then by name.
  Original: the index hB builds and the search service queries."
  [docs query]
  (let [q (some-> query str/lower-case str/trim)
        wanted (remove empty? (str/split (or q "") word-separators))]
    (->> docs
         (filter (fn [doc]
                   (let [words (doc-words doc)]
                     (every? (fn [w] (some #(str/starts-with? % w) words)) wanted))))
         (sort-by (juxt #(if (and (seq q) (some-> (:name %) (str/starts-with? q))) 0 1) :name)))))

(flow/reg-sub ::search-results
              ;; The members of `workspace-id` matching `query`, as members.
              (fn [db workspace-id query]
                (let [members (get-in db [:members workspace-id :members])]
                  (keep (fn [{:keys [user-id]}] (get members user-id))
                        (search (get-in db [:members workspace-id :search]) query)))))

(defn load-members-success [db workspace-id {:keys [body]}]
  (let [{guests true members false} (group-by (comp boolean :guest?) body)]
    (-> db
        (assoc-in [:members workspace-id :members] (into {} (map (juxt :user-id identity)) members))
        (assoc-in [:members workspace-id :guests] (into {} (map (juxt :user-id identity)) guests))
        (assoc-in [:members workspace-id :search] (mapv normalized-names body))
        (assoc-in [:members workspace-id :loading?] false))))

(defn load-members [db workspace-id]
  (if (get-in db [:members workspace-id :loading?])
    db
    (-> (api/request db {:action "workspace.list-members" :params {:workspace-id workspace-id}}
                     #(flow/dispatch ::load-members-success workspace-id %) nil)
        (assoc-in [:members workspace-id :loading?] true))))

(flow/reg-event ::load-members load-members)
(flow/reg-event ::load-members-success load-members-success)

(flow/reg-sub ::stats (fn [db workspace-id] (get-in db [::stats workspace-id])))

(defn load-stats-success [db workspace-id {:keys [body]}]
  (let [db (assoc-in db [::stats workspace-id] body)
        db (reduce (fn [db [event & args]] (apply flow/dispatch-next db event args)) db (::on-stats-success-events db))]
    (dissoc db ::on-stats-success-events)))

(defn load-stats [db workspace-id]
  (if (get-in db [::stats workspace-id :loading?])
    db
    (-> (api/request db {:action "workspace.get-member-stats" :params {:workspace-id workspace-id}}
                     #(flow/dispatch ::load-stats-success workspace-id %) nil)
        (assoc-in [::stats workspace-id :loading?] true))))

(flow/reg-event ::load-stats load-stats)
(flow/reg-event ::load-stats-success load-stats-success)
