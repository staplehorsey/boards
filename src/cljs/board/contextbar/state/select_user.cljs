(ns board.contextbar.state.select-user
  "The state of the assignee picker's list: the text searched for and which
  person is marked. The people are the board's mention suggestions. Original:
  board.contextbar.state.select-user (H1g, I1g, J1g, M1g, N1g)."
  (:require [items.state.mention-suggestions :as suggestions]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::search-text (fn [root] (str (:search-text root))) [::root])
(flow/reg-sub ::selected-idx (fn [root] (:selected-idx root)) [::root])

(defn people
  "The users among `board-id`'s suggestions. Original: vjd."
  [db board-id]
  (filterv #(= :user (:kind %)) (get-in db [::suggestions/root board-id :suggestions])))

(flow/reg-sub ::people (fn [db board-id] (people db board-id)))

(flow/reg-sub ::selected-member
              ;; Original: N1g.
              (fn [db board-id]
                (when-let [i (get-in db [::root :selected-idx])]
                  (get (people db board-id) i))))

(defn reset-state
  "The picker opened, or its text was cleared: nothing is searched for or
  marked, and everyone is asked for. Original: H1g."
  [db board-id]
  (-> (dissoc db ::root)
      (suggestions/set-search-text board-id "")))

(flow/reg-event ::reset-state reset-state)

(defn set-search-text
  "The text searched for changed. Original: J1g."
  [db text board-id]
  (-> (assoc db ::root {:search-text text :selected-idx 0})
      (suggestions/set-search-text board-id text)))

(flow/reg-event ::set-search-text set-search-text)

(defn update-selected-idx
  "Marks person `idx`, or the one `delta` after the marked one (the first or
  last when none is). Original: M1g."
  [db board-id {:keys [idx delta]}]
  (let [n (count (people db board-id))
        k (get-in db [::root :selected-idx])
        i (or idx (if k (+ k delta) (cond (neg? delta) -1 (pos? delta) 0)))]
    (assoc-in db [::root :selected-idx] (when (and i (pos? n)) (mod (+ (mod i n) n) n)))))

(flow/reg-event ::update-selected-idx update-selected-idx)
