(ns desktop.tabs.history.state
  "Each desktop tab's back and forward history, and the tabs closed most
  recently (to reopen). Original: desktop.tabs.history.state (main.js:235283,
  457590).

      {::root {:history {tab-id [{:old-path :new-path} …]}
               :forward-history {tab-id [{:old-path :new-path} …]}
               :closed-tabs [[{:tab {:id :path} :history […] :forward-history […]} …] …]}}

  A history entry is a navigation from :old-path to :new-path, newest last;
  closed tabs are kept in batches (the tabs one close closed), newest last."
  (:require [uni.flow :as flow]))

(def max-closed
  "How many batches of closed tabs are kept. Original: 64."
  64)

(defn update-root
  "Original: d9d."
  [db f & args]
  (update db ::root #(apply f % args)))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::history (fn [root tab-id] (get-in root [:history tab-id] [])) [::root])
(flow/reg-sub ::forward-history (fn [root tab-id] (get-in root [:forward-history tab-id] [])) [::root])
(flow/reg-sub ::can-go-back? (fn [history _] (boolean (seq history))) (fn [tab-id] [::history tab-id]))
(flow/reg-sub ::can-go-forward? (fn [history _] (boolean (seq history))) (fn [tab-id] [::forward-history tab-id]))
(flow/reg-sub ::closed-tabs (fn [root] (get root :closed-tabs [])) [::root])
(flow/reg-sub ::anything-to-reopen? (fn [closed] (boolean (seq closed))) [::closed-tabs])
(flow/reg-sub ::multiple-tabs-to-reopen? (fn [closed] (> (count (peek closed)) 1)) [::closed-tabs])

(defn on-tabs-closed
  "Keeps `tabs` (just closed together) and their histories to reopen, and
  forgets their histories. Original: p9d."
  [db tabs]
  (let [ids (map :id tabs)
        batch (vec (for [{:keys [id path]} tabs]
                     {:tab {:id id :path path}
                      :history (flow/sub db ::history id)
                      :forward-history (flow/sub db ::forward-history id)}))
        closed (conj (flow/sub db ::closed-tabs) batch)
        closed (if (<= (count closed) max-closed) closed (vec (rest closed)))]
    (-> db
        (update-root assoc :closed-tabs closed)
        (update-root update :history #(apply dissoc % ids))
        (update-root update :forward-history #(apply dissoc % ids)))))

(flow/reg-event ::on-tabs-closed on-tabs-closed)
