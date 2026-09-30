(ns board.actionbar.state
  "The bottom action bar (undo/redo, time machine, zoom)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::user-hide-actionbar? ::user-hide-actionbar?)
(flow/reg-event ::set-user-hide-actionbar (fn [db hide?] (assoc db ::user-hide-actionbar? hide?)))

;; True when a module needs the action bar hidden for a viewport (e.g. presenting).
(flow/reg-multi-sub ::force-hide-actionbar? (fn [inputs] (boolean (some identity (vals inputs)))))

(flow/reg-sub ::show-actionbar? (fn [{:keys [user-hide-actionbar? force-hide-actionbar?]} _]
                                  (and (not user-hide-actionbar?) (not force-hide-actionbar?)))
              (fn [vk] {:user-hide-actionbar? [::user-hide-actionbar?] :force-hide-actionbar? [::force-hide-actionbar? vk]}))
