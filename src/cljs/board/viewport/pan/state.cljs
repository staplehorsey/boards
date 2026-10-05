(ns board.viewport.pan.state
  "Quick pan mode (the Pan tool, or holding space). Original:
  board.viewport.pan.state (main.js:213785-213850, 445668-445690)."
  (:require [board.history.state]
            [board.tool.state]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(defn- update-root [db f & args] (apply update db ::root f args))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::start-pan :start-pan [::root])
(flow/reg-event ::set-start-pan (fn [db pos] (update-root db assoc :start-pan pos)))

(defn end-quick-pan-mode [db]
  (update-root db dissoc :quick-pan-mode? :persistent-quick-pan? :transient-pan? :touch-pan-mode?))

(defn set-quick-pan-mode [db {:keys [on? persistent?]}]
  (if on?
    (update-root db (fn [root]
                      (cond-> (assoc root :quick-pan-mode? on?)
                        (some? persistent?) (assoc :persistent-quick-pan? persistent?)
                        (not persistent?) (assoc :transient-pan? true))))
    (end-quick-pan-mode db)))

(defn end-transient-pan
  "Leaves quick pan mode unless it is the persistent (Pan tool) one. Original: PMc."
  [db]
  (let [db (update-root db dissoc :transient-pan?)]
    (if (get-in db [::root :persistent-quick-pan?]) db (end-quick-pan-mode db))))

(flow/reg-event ::end-quick-pan-mode end-quick-pan-mode)
(flow/reg-event ::set-quick-pan-mode set-quick-pan-mode)
(flow/reg-sub ::quick-pan-mode? :quick-pan-mode? [::root])
(flow/reg-sub ::persistent-quick-pan? :persistent-quick-pan? [::root])
(flow/reg-sub ::transient-pan? (fn [root] (boolean (:transient-pan? root))) [::root])
(flow/reg-sub ::touch-pan-mode? :touch-pan-mode? [::root])
(flow/reg-event ::set-touch-pan-mode
                ;; Original: RMc.
                (fn [db on?] (update-root db assoc :touch-pan-mode? on?)))

;; An embed, or a viewport some module locks (presenting, cropping an image),
;; only pans. Original: WMc.
(flow/reg-multi-sub ::force-pan-mode?
                    (fn [inputs vk] (boolean (or (:embed? vk) (some identity (vals inputs))))))

;; A pane in history mode only pans too.
(flow/reg-multi-sub-input ::force-pan-mode? ::history-mode?
                          (fn [vk] [:board.history.state/history-mode? (:pane-id vk)]))

(flow/reg-sub ::pan-mode?
              ;; Original: YMc.
              (fn [{:keys [quick-pan-mode? touch-pan-mode? force-pan-mode?]}]
                (or quick-pan-mode? touch-pan-mode? force-pan-mode?))
              (fn [vk] {:quick-pan-mode? [::quick-pan-mode?] :touch-pan-mode? [::touch-pan-mode?]
                        :force-pan-mode? [::force-pan-mode? vk]}))

;; Choosing a tool leaves quick pan mode.
(hooks/add-hook :board.tool.state/on-will-set-tool ::on-will-set-tool (fn [db & _] (end-quick-pan-mode db)))
