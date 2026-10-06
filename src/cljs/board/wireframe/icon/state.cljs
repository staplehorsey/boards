(ns board.wireframe.icon.state
  "The wireframe icon tool, with its own icon picker (filled icons, no
  decoration choice). Original: Ski, select-icon (Rki) and the :w-icon methods
  (main.js:351887, 507040-507110)."
  (:require [account.userevent.state]
            [board.icon.object :as object]
            [board.movable.state.add :as add]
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

(def picker-id "The wireframe icon tool's picker. Original: Elj." :icon-picker/wireframe-toolbar)

(defn select-icon
  "Picks `icon-name`: the placeholder becomes a wireframe icon, shown at once unless `visible?`
  is false (a touch), and the icon is among the recent ones. Original: Rki."
  [db icon-name visible?]
  (let [search (flow/sub db ::icon/search-query picker-id)]
    (-> (add/select-placement-tool
         db :w-icon :visible? visible? :cursor add/crosshair-cursor :no-object-select? true
         :edit-object #(object/icon-object-update % {:icon-name icon-name :search search}))
        (icon/add-recent-icons [icon-name]))))

(flow/reg-event ::select-icon select-icon)

(defmethod toolbar/toolbar-width-for-key [:tool :w-icon] [_] 212)

(defmethod toolbar/toolbar-item :w-icon [k]
  (toolbar/tool-item k {:title "Icon" :on-click #(flow/dispatch ::select-icon-tool)}))

(defmethod tool/on-tool-unselect :w-icon [db _ {:keys [shortcut]}]
  (flow/dispatch :account.userevent.state/track :toolbar-submenu-abandon
                 {:name :icon-menu :context (flow/sub db :board.toolbar.mode.state/toolbar-mode) :shortcut shortcut}))
