(ns board.grid.state
  "The dot grid: its spacing per board mode and whether it is hidden."
  (:require [account.state.user :as user]
            [board.toolbar.mode.state :as mode]
            [uni.flow :as flow]))

(defmulti grid-mode-size identity)
(defmulti grid-mode-big-size identity)
(defmulti mode-large-nudge-size identity)
(defmulti grid-mode-color identity)
(defmulti grid-mode-big-color identity)
(defmulti grid-mode-min-zoom identity)

(defmethod grid-mode-size :default [_] 12)
(defmethod grid-mode-big-size :default [_] 24)
(defmethod mode-large-nudge-size :default [_] 48)
(defmethod grid-mode-color :default [_] "#BCC7D1")
(defmethod grid-mode-big-color :default [_] "#C8D3DE")
(defmethod grid-mode-min-zoom :default [_] 1)

;; Per-mode values (registered next to each mode in the original).
(defmethod grid-mode-size :flowchart [_] 12)
(defmethod grid-mode-big-size :flowchart [_] 24)
(defmethod grid-mode-min-zoom :flowchart [_] 1)
(defmethod grid-mode-size :notes [_] 12)
(defmethod grid-mode-big-size :notes [_] nil)
(defmethod grid-mode-min-zoom :notes [_] 1)
(defmethod grid-mode-color :notes [_] "oklch(85% 0.019119 248)")
(defmethod grid-mode-size :tasks [_] 12)
(defmethod grid-mode-big-size :tasks [_] nil)
(defmethod grid-mode-min-zoom :tasks [_] 1)
(defmethod grid-mode-color :tasks [_] "oklch(85% 0.019119 248)")
(defmethod grid-mode-size :wireframe [_] 1)
(defmethod mode-large-nudge-size :wireframe [_] 12)
(defmethod grid-mode-color :wireframe [_] "#CCD8E3")
(defmethod grid-mode-big-color :wireframe [_] "#BCC7D1")
(defmethod grid-mode-min-zoom :wireframe [_] nil)

(defn set-hide-grid [db hide?]
  (user/update-user-data db [:settings :hide-grid?] hide?))

(flow/reg-event ::set-hide-grid set-hide-grid)

(flow/reg-multi-sub ::force-hide-grid? (fn [inputs] (some boolean (vals inputs))))

(flow/reg-sub ::hide-grid?
              (fn [{:keys [force-hide-grid? hide-grid-setting?]}] (or force-hide-grid? hide-grid-setting?))
              (fn [vk] {:force-hide-grid? [::force-hide-grid? vk]
                        :hide-grid-setting? [::user/user-data [:settings :hide-grid?]]}))

(flow/reg-sub ::grid-size
              (fn [{:keys [toolbar-mode hide-grid?]}] (if hide-grid? 1 (grid-mode-size toolbar-mode)))
              (fn [vk] {:toolbar-mode [::mode/toolbar-mode-for vk] :hide-grid? [::hide-grid? vk]}))

(flow/reg-sub ::large-nudge-size mode-large-nudge-size (fn [vk] [::mode/toolbar-mode-for vk]))
(flow/reg-sub ::snap-distance (fn [size] (/ size 2)) (fn [vk] [::grid-size vk]))
