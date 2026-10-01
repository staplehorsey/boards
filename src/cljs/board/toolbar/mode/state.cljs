(ns board.toolbar.mode.state
  "Board modes (:flowchart, :notes, :tasks, :wireframe, or read-only :view /
  :comment), stored per viewport; the file's user item remembers the last one."
  (:require [board.tool.state :as tool]
            [board.viewport-data.state :as viewport-data]
            [board.viewport.pan.state :as pan]
            [board.viewport.state :as viewport]
            [items.state]
            [items.state.access :as access]
            [items.state.user-items :as user-items]
            [task.features :as task]
            [uni.flow :as flow]))

(def read-only-modes #{:view :comment})

(defn mode-available? [mode tasks-in-boards? notes-in-boards?]
  (case mode
    :tasks tasks-in-boards?
    :notes notes-in-boards?
    true))

(defn set-viewport-mode [db vk mode]
  (viewport-data/update-viewport db vk assoc ::mode mode))

(flow/reg-event ::set-viewport-mode set-viewport-mode)

(defn toolbar-mode-for
  "The viewport's mode: read-only when the user can't write, else the chosen
  mode, the file's last mode, or :flowchart."
  [{:keys [viewport-data ui can-write-content? can-comment? tasks-in-boards? notes-in-boards?]} vk]
  (let [chosen (::mode viewport-data)
        mode (or (when-not can-write-content? (if can-comment? :comment :view))
                 chosen
                 (get-in ui [:data :mode])
                 :flowchart)
        mode (if (mode-available? mode tasks-in-boards? notes-in-boards?) mode :flowchart)]
    ;; Remember the mode on the viewport the first time it is resolved.
    (when (and (not chosen) (not (contains? read-only-modes mode)))
      (flow/dispatch ::set-viewport-mode vk mode))
    mode))

(flow/reg-sub ::toolbar-mode-for toolbar-mode-for
              (fn [{:keys [file-id] :as vk}]
                {:viewport-data [::viewport-data/viewport-data vk]
                 :ui [::user-items/file-user-item file-id]
                 :can-write-content? [::access/can-write-content? file-id]
                 :can-comment? [::access/can-comment? file-id]
                 :tasks-in-boards? [::task/tasks-in-boards? file-id]
                 :notes-in-boards? [::task/notes-in-boards?]}))

(flow/reg-sub ::toolbar-mode identity [::toolbar-mode-for [::viewport/focused-pane-viewport-key]])

(defmulti toolbar-mode-name "Original: $Oc." identity)
(defmethod toolbar-mode-name :default [_] "Diagram")
(defmethod toolbar-mode-name :wireframe [_] "Wireframe")
(defmethod toolbar-mode-name :notes [_] "Card")
(defmethod toolbar-mode-name :tasks [_] "Card")
(defmethod toolbar-mode-name :comment [_] "Comment")
(defmethod toolbar-mode-name :view [_] "View")

(defmulti toolbar-mode-shortcut "Original: MVg." identity)
(defmethod toolbar-mode-shortcut :default [_] nil)
(defmethod toolbar-mode-shortcut :flowchart [_] "Q")
(defmethod toolbar-mode-shortcut :wireframe [_] "W")
(defmethod toolbar-mode-shortcut :notes [_] "shift-C")
(defmethod toolbar-mode-shortcut :tasks [_] "shift-C")

;; Tools that stay selected across a mode switch.
(def ^:private mode-independent-tools #{:connector :frame :freehand :icon :link :add-template :text})

(defn switch-mode-for
  "Switches the viewport's mode and remembers it on the file. Original: OVg."
  ([db vk mode] (switch-mode-for db vk mode nil))
  ([db {:keys [file-id] :as vk} mode _opts]
   (let [item (flow/sub db :items.state/item file-id)
         keep-tool? (contains? mode-independent-tools (:type (flow/sub db ::tool/active-pri-tool)))
         db (-> (set-viewport-mode db vk mode)
                (user-items/assoc-in-user-item-data item [:mode] mode))]
     ;; (The original also records a :toolbar-switch-mode usage event.)
     (if keep-tool? db (tool/unset-pri-tool db)))))

(flow/reg-event ::switch-mode-for switch-mode-for)

(defn select-default-tool-for-mode
  "Read-only modes start with the pan tool, others with selection. Original: YOc."
  [db vk]
  (let [mode (flow/sub db ::toolbar-mode-for vk)
        db (tool/unset-pri-tool db)]
    (if (contains? read-only-modes mode)
      (pan/set-quick-pan-mode db {:on? true :persistent? true})
      (pan/end-quick-pan-mode db))))

(flow/reg-event ::select-default-tool-for-mode select-default-tool-for-mode)

(defn switch-mode
  "Switches the focused pane's board mode. Original: jL."
  ([db mode] (switch-mode db mode nil))
  ([db mode opts]
   (switch-mode-for db (flow/sub db ::viewport/focused-pane-viewport-key) mode opts)))

(flow/reg-event ::switch-mode switch-mode)
