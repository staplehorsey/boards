(ns board.wireframe.frame.state
  "The wireframe frames tool (device frames): picked alone it shows the frame
  picker; picked with a frame type it places that frame. Original: Xzf and
  the :frame pri-tool (main.js:474263-474292)."
  (:require [board.toolbar.mode.state]
            [account.userevent.state]
            [board.frame.model :as frame]
            [board.frame.state :as frame-state]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :frame [k]
  {:key k :type :frame :icon :obj-wireframe-frames-20 :tooltip "Frames" :shortcut ["F"] :no-object-select? true})

(defn select-frame-tool
  "Original: Xzf. (Its :toolbar-submenu-open usage event goes nowhere locally.)"
  [db & {:keys [frame]}]
  (-> (tool/select-pri-tool db :frame :no-object-select? (some? frame))
      (frame-state/select-frame (when frame (assoc (get frame/frame-types frame) :key frame)))))

(flow/reg-event ::select-frame-tool select-frame-tool)

;; Leaving the frame picker without picking a frame. Original: the :frame
;; on-tool-unselect method (main.js:474293).
(defmethod tool/on-tool-unselect :frame [db _ {:keys [shortcut]}]
  (when-not (flow/sub db :board.frame.state/selected-frame)
    (flow/dispatch :account.userevent.state/track :toolbar-submenu-abandon
                   {:name :wireframe-frame-menu :context (flow/sub db :board.toolbar.mode.state/toolbar-mode)
                    :shortcut shortcut})))
