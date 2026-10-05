(ns items.recent.state
  "Recently viewed items, per workspace. Original: items.recent.state (NBc-cCc,
  main.js:210143-210260, 442564-442614) and the selection hook of
  items.suggested.state.recent (kOd, 454382-454385).

      {::recent-items {workspace-id {item-id last-viewed-ms}}}

  The original also saves each view on the server (items.update-recent) and
  fetches the list from it (items.list-recents); the local host answers those
  with nothing, so the cache built here in the session is the whole list."
  (:require [app.api :as api]
            [items.state :as items]
            [items.state.ops]
            [items.state.select]
            [items.trash.state]
            [red.hooks :as hooks]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::root ::recent-items)

(defn- update-cache
  "Original: QBc."
  [db workspace-id entries]
  (update-in db [::recent-items workspace-id]
             (fn [m] (reduce (fn [m {:keys [item-id last-viewed]}] (assoc m item-id last-viewed)) (or m {}) entries))))

(flow/reg-event ::update-recent-items-cache update-cache)

(defn- library-folder? [item] (= :library (get-in item [:data :folder-type])))

(defn- recent-item?
  "Original: GBc."
  [item]
  (or (contains? #{:task :folder :section :file :multipage :pinlist :trash} (:item-type item))
      (not (library-folder? item))))

(defn update-recent
  "Records that `item-id` was viewed now. Original: UBc."
  [db item-id]
  (let [workspace-id (flow/sub db :items.state/item-workspace-id item-id)
        item (flow/sub db :items.state/item item-id)]
    (if (and (flow/sub db :app.api/logged-in?)
             item
             (recent-item? item)
             workspace-id
             (flow/sub db :items.state/synced-item? item-id))
      (update-cache db workspace-id [{:item-id item-id :last-viewed (js/Date.now)}])
      db)))

(flow/reg-event ::update-recent update-recent)

(defn fetch-recent-items-success
  "Original: RBc (wWj)."
  [db workspace-id {:keys [body]}]
  (-> (update-cache db workspace-id (map #(select-keys % [:item-id :last-viewed]) body))
      (update ::fetching disj workspace-id)))

(flow/reg-event ::fetch-recent-items-success fetch-recent-items-success)

(defn fetch-recent-items
  "Asks for the workspace's recently viewed items, unless that is under way.
  Original: x4h (items.list-recents)."
  ([db] (fetch-recent-items db (flow/sub db :workspace.state.get/active-workspace-id)))
  ([db workspace-id]
   (if (contains? (::fetching db) workspace-id)
     db
     (-> (api/request db {:action "items.list-recents" :params {:workspace-id workspace-id}}
                      #(flow/dispatch ::fetch-recent-items-success workspace-id %) nil)
         (update ::fetching (fnil conj #{}) workspace-id)))))

(flow/reg-event ::fetch-recent-items fetch-recent-items)

(defn remove-item
  "Original: WBc."
  [db item-id]
  (let [workspace-id (or (flow/sub db :items.state/item-workspace-id item-id)
                         (flow/sub db :workspace.state.get/active-workspace-id))]
    (update-in db [::recent-items workspace-id] dissoc item-id)))

(flow/reg-event ::remove-item remove-item)
(hooks/add-hook :items.state.ops/cleanup-deleted-item-hook ::remove-item remove-item)

;; Original: kOd, as the selection hook :items.suggested.state.recent/
;; add-to-recent-items-after-selection (skipped while the global search,
;; not ported, is open).
(hooks/add-hook :items.state.select/did-select-item-hook ::add-to-recent-items-after-selection
                (fn [db _previous item & _] (update-recent db (:item-id item))))

(flow/reg-sub ::recent-items
              (fn [{:keys [root active-workspace-id]}]
                ;; Original: XBc, newest first (the cache is a priority map).
                (->> (get root active-workspace-id)
                     (sort-by val >)
                     (map (fn [[item-id last-viewed]] {:item-id item-id :last-viewed last-viewed}))
                     (remove #(flow/<sub :items.trash.state/item-or-parent-removed? (:item-id %)))))
              {:root [::root] :active-workspace-id [:workspace.state.get/active-workspace-id]})

(defn- of-type?
  "Original: LBc."
  [item type]
  (let [t (items/item-type item)]
    (cond (nil? t) true
          (= :all type) true
          (= :file type) (contains? #{:folder :file :multipage} t)
          :else (= type t))))

(flow/reg-sub ::recent-items-item-explorer
              (fn [recents n type]
                ;; Original: YBc.
                (->> recents
                     (map (fn [{:keys [item-id last-viewed] :as entry}]
                            (if-let [item (flow/<sub :items.state/item item-id)]
                              (assoc item :last-viewed last-viewed)
                              entry)))
                     (filter #(of-type? % type))
                     (take n)
                     doall))
              (fn [& _] [::recent-items]))
