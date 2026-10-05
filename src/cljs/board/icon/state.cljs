(ns board.icon.state
  "The icon tool. Original: vXg (main.js:469688-469706)."
  (:require [board.toolbar.mode.state]
            [account.userevent.state]
            [board.tool.state :as tool]
            [board.toolbar.state :as toolbar]
            [icon.state :as icon]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :icon [k]
  {:key k :type :icon :icon :icons-20 :tooltip "Icon" :shortcut ["X"]})

;; Resets the board toolbar's icon picker, then picks the tool. (Its
;; :toolbar-submenu-open usage event goes nowhere locally.)
(flow/reg-event ::select-icon-tool
                (fn [db & _] (tool/select-pri-tool (icon/reset-tool db :icon-picker/board-toolbar) :icon)))

(defmethod toolbar/toolbar-width-for-key [:tool :icon] [_] 212)

;; Original: the :icon on-tool-unselect method (main.js:469708).
(defmethod tool/on-tool-unselect :icon [db _ {:keys [shortcut]}]
  (flow/dispatch :account.userevent.state/track :toolbar-submenu-abandon
                 {:name :icon-menu :context (flow/sub db :board.toolbar.mode.state/toolbar-mode) :shortcut shortcut}))
