(ns board.wireframe.icon.state
  "The wireframe icon tool, with its own icon picker (filled icons, no
  decoration choice). Original: Ski and the :w-icon methods (main.js:507040-507110).
  TODO(port): placing icons (:board.wireframe.icon.state/select-icon)."
  (:require [account.userevent.state]
            [board.tool.state :as tool]
            [board.toolbar.mode.state]
            [board.toolbar.state :as toolbar]
            [icon.state :as icon]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :w-icon [k]
  {:key k :type :w-icon :icon :icons-20 :tooltip "Icon" :shortcut ["X"]})

(defn select-icon-tool
  "Resets the wireframe toolbar's icon picker, then picks the tool.
  Original: Ski. (Its :toolbar-submenu-open usage event goes nowhere locally.)"
  [db & _]
  (-> (tool/select-pri-tool db :w-icon)
      (icon/reset-tool :icon-picker/wireframe-toolbar :deco :fill :max-recent-icons 12)))

(flow/reg-event ::select-icon-tool select-icon-tool)

(defmethod toolbar/toolbar-width-for-key [:tool :w-icon] [_] 212)

(defmethod toolbar/toolbar-item :w-icon [k]
  (toolbar/tool-item k {:title "Icon" :on-click #(flow/dispatch ::select-icon-tool)}))

(defmethod tool/on-tool-unselect :w-icon [db _ {:keys [shortcut]}]
  (flow/dispatch :account.userevent.state/track :toolbar-submenu-abandon
                 {:name :icon-menu :context (flow/sub db :board.toolbar.mode.state/toolbar-mode) :shortcut shortcut}))
