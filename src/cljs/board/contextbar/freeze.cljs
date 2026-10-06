(ns board.contextbar.freeze
  "Keeps the context bar from being drawn again on every keystroke: while
  text is typed, the bar's controls read the objects as they were when typing
  began, and catch up once typing pauses (or an edit from the bar itself is
  made). The original draws only what changed; this bar re-renders every
  control that reads an object, which costs more than the typing."
  (:require [items.state]
            [uni.flow :as flow]))

(def ^:private pause-ms 250)

(flow/reg-sub ::frozen (fn [db file-id] (get-in db [::frozen file-id])))

(flow/reg-sub ::bar-children
              ;; The objects of board `file-id` as the bar shows them.
              (fn [{:keys [live frozen]} _file-id] (or frozen live))
              (fn [file-id] {:live [:items.state/parent-children file-id]
                             :frozen [::frozen file-id]}))

(defonce ^:private timer (atom nil))

(defn unfreeze [db file-id] (update db ::frozen dissoc file-id))

(defn unfreeze!
  "The bar catches up now (an edit from the bar itself)."
  [file-id]
  (some-> @timer js/clearTimeout)
  (reset! timer nil)
  (swap! flow/app-db unfreeze file-id))

(defn freeze
  "Typing happens on board `file-id`: the bar keeps showing its objects as
  they are now until typing pauses."
  [db file-id]
  (flow/on-after-flush
   (fn []
     (some-> @timer js/clearTimeout)
     (reset! timer (js/setTimeout #(unfreeze! file-id) pause-ms))))
  (cond-> db
    (not (get-in db [::frozen file-id]))
    (assoc-in [::frozen file-id] (get-in db [:items file-id :woc :items]))))
