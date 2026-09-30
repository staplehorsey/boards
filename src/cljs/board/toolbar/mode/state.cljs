(ns board.toolbar.mode.state
  "Board modes (:flowchart, :notes, :tasks, :wireframe, or read-only :view /
  :comment), stored per viewport; the file's user item remembers the last one."
  (:require [board.viewport-data.state :as viewport-data]
            [board.viewport.state :as viewport]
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
