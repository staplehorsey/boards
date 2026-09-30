(ns board.toolbar.views.shared
  "Select and Pan, shared by every toolbar mode. Original: nZg/oZg/rZg/sZg
  (main.js:313030-313044)."
  (:require [board.tool.state :as tool]
            [board.viewport.main.state]
            [board.viewport.pan.state :as pan]
            [uni.flow :as flow]))

(flow/reg-sub ::pan-tool-active? identity (fn [] [::pan/pan-mode? [:board.viewport.main.state/selected-file-viewport-key]]))

(flow/reg-sub ::selection-tool-active?
              (fn [{:keys [pri-tool pan-tool-active?]}] (and (nil? pri-tool) (not pan-tool-active?)))
              {:pri-tool [::tool/active-pri-tool] :pan-tool-active? [::pan-tool-active?]})

(flow/reg-event ::select-pan-tool
                (fn [db] (pan/set-quick-pan-mode (tool/unselect-tool db) {:on? true :persistent? true})))
(flow/reg-event ::select-selection-tool (fn [db] (pan/end-quick-pan-mode (tool/unselect-tool db))))
