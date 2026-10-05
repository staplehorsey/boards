(ns board.toolbar.state
  "Toolbar UI state: which content it shows, its width, hover and tool
  dragging. Original: board.toolbar.state (main.js:232319-232340, 455924-455960)."
  (:require [board.tool.state :as tool]
            [board.toolbar.mode.state :as mode]
            [uni.flow :as flow]))

;; The active tool's background, by board mode.
(def active-tool-colors
  {:flowchart "oklch(54% 0.2478 301)" :wireframe "oklch(57% 0.220195 280)" :tasks "oklch(60% 0.1061 184)"})

(defn active-tool-color
  "Original: Lyd."
  [toolbar-mode]
  (get active-tool-colors toolbar-mode (active-tool-colors :flowchart)))

(defn toolbar-key
  "[:tool type] while a tool is active, else [:mode toolbar-mode]. Original: Qyd."
  [{:keys [toolbar-mode active-tool]}]
  (if-let [type (:type active-tool)] [:tool type] [:mode toolbar-mode]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::toolbar-key toolbar-key
              {:toolbar-mode [::mode/toolbar-mode] :active-tool [::tool/active-pri-tool]})

(defmulti toolbar-width-for-key
  "The toolbar width for a toolbar key, when it isn't the default."
  :toolbar-key)
(defmethod toolbar-width-for-key :default [_] nil)

(defn toolbar-width
  "Original: Syd."
  [inputs]
  (or (toolbar-width-for-key inputs) 44))

(flow/reg-sub ::cursor-on-toolbar? :cursor-on-toolbar? [::root])
(flow/reg-event ::set-cursor-on-toolbar (fn [db on?] (assoc-in db [::root :cursor-on-toolbar?] on?)))

(flow/reg-sub ::tools-dragging :tools-dragging [::root])
(flow/reg-sub ::tool-dragging? (fn [dragging tool-key] (boolean (get dragging tool-key))) [::tools-dragging])
(flow/reg-sub ::any-tool-dragging? (fn [dragging] (boolean (some val dragging))) [::tools-dragging])
(flow/reg-event ::set-tool-dragging? (fn [db tool-key dragging?] (assoc-in db [::root :tools-dragging tool-key] dragging?)))

(defmulti toolbar-item
  "A tool's entry in the All tools menu: :title, :tags, :icon, :shortcut,
  :on-click, :add-menu {:weight :parent?}, and for a parent's children
  :category. Original: G1 (board.toolbar.state/toolbar-item)."
  identity)
(defmethod toolbar-item :default [_] nil)

(defn tool-item
  "Tool `k`'s pri-tool description with `item` merged in. Original: xR."
  [k item]
  (merge (tool/pri-tool k) item))
