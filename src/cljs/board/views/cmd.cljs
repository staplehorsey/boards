(ns board.views.cmd
  "A board's commands in the command menu, registered while the board is open:
  modes and tools, shapes, wireframe components and frames, object
  arrangement, editing and view. Original: the groups of S7h — h7h, p7h, C7h,
  g6h, R7h (main.js:344673-345113) — with their command maps."
  (:require [board.print.state :as print-state]
            [board.mermaid.export :as mermaid]
            [board.share.copy-as :as copy-as]
            [board.debug.state.search]
            [items.state.tip]
            [board.attachment.state :as attachment]
            [board.clipboard.state]
            [board.clipboard.paste]
            [board.input.state]
            [editor.core.state.upd]
            [board.contextbar.views.controls :as c]
            [board.contextbar.views.palette :as palette]
            [board.flowchart.tools.state :as shape-tools]
            [board.group.object.state]
            [board.group.state.upd]
            [board.sequence-diagram.compound.tool]
            [workspace.state.get]
            [board.grid.state]
            [board.history.state]
            [board.icon.state]
            [board.link.state]
            [board.mindmap.state]
            [board.multiplayer.state]
            [board.object.state.align]
            [board.layout.state :as layout-state]
            [board.object.model :as object-model]
            [board.object.state.lock :as lock]
            [board.plan.stack.state]
            [board.plan.task.state]
            [board.selection.state]
            [board.simple-note.state]
            [board.timer.state]
            [board.voting.state]
            [board.state.access]
            [app.api]
            [board.template.state]
            [template.state]
            [board.text.object.state]
            [board.text.state :as text]
            [board.toolbar.mode.state]
            [board.toolbar.views.shared]
            [board.undo.checkpoint.state]
            [board.undo.state]
            [board.viewport.state]
            [board.wireframe.element.state]
            [board.wireframe.frame.state]
            [board.freehand.state]
            [board.connector.state]
            [clojure.set :as set]
            [clojure.string]
            [board.frame.section.state]
            [app.snackbar.state]
            [command.registry :as registry]
            [reagent.core :as r]
            [file.views.cmd :as file-cmd]
            [common.clipboard.state]
            [items.state.access]
            [items.state.ops]
            [items.url]
            [red.clipboard :as clipboard]
            [task.features]
            [uni.flow :as flow :refer [<sub]]))

(defn- commands [cmds] (into [:<>] (for [c cmds :when c] ^{:key (:id c)} [registry/command c])))

;; ---------------------------------------------------------------------------
;; Modes and tools (h7h)

(def ^:private mode-titles {:flowchart "Diagram" :wireframe "Wireframe" :tasks "Card" :notes "Note"})

(defn- mode-command
  "Original: C1h."
  [{:keys [id mode-key icon shortcut hidden?]}]
  {:id id :title (str (mode-titles mode-key) " mode") :category :tools :icon icon :shortcut shortcut
   :when :kb-pred/readwrite :hidden? hidden?
   :on-invoke-event [:board.toolbar.mode.state/switch-mode mode-key {:shortcut shortcut}]})

(defn- card-mode-command
  "Original: E1h."
  [mode]
  (mode-command {:id :board-card-mode :mode-key (or mode :tasks) :icon :obj-card-outline-20 :shortcut "shift-c"
                 :hidden? (nil? mode)}))

(def ^:private tool-commands
  "Original: J6h … $6h."
  {:select {:id :tool-select :title "Select" :category :tools :icon :cursor-20 :shortcut "esc"
            :on-invoke-event [:board.toolbar.views.shared/select-selection-tool]}
   :pan {:id :tool-pan :title "Pan" :category :tools :icon :hand-20 :shortcut "space"
         :on-invoke-event [:board.toolbar.views.shared/select-pan-tool]}
   :text {:id :tool-text :title "Text" :icon :obj-text-20 :category :tools :shortcut "T" :when :kb-pred/readwrite
          :on-invoke-event [:board.text.object.state/select-text-tool]}
   :sticky-note {:id :tool-sticky-note :title "Sticky note" :icon :obj-sticky-20 :category :tools :shortcut "N"
                 :when :kb-pred/readwrite :on-invoke-event [:board.simple-note.state/select-simple-note-tool]}
   :connector {:id :tool-connector :title "Connector" :icon :connector-elbow-20 :category :tools :shortcut "C"
               :when :kb-pred/readwrite :on-invoke-event [:board.connector.state/select-connector-tool]}
   :freehand {:id :tool-freehand :title "Freehand drawing" :icon :pen-outline-20 :category :tools :shortcut "H"
              :when :kb-pred/readwrite :on-invoke-event [:board.freehand.state/select-freehand-tool]}
   :icon {:id :tool-icon :title "Icon" :icon :icons-20 :category :tools :shortcut "X" :when :kb-pred/readwrite
          :on-invoke-event [:board.icon.state/select-icon-tool]}
   :stack {:id :tool-stack :title "Stack" :icon :obj-stack-20 :category :tools :shortcut "S" :when :kb-pred/readwrite
           :on-invoke-event [:board.plan.stack.state/select-stack-tool]}
   :mindmap {:id :tool-mindmap :title "Mind map" :icon :obj-mind-map-horz-curvy-20 :category :tools :shortcut "M"
             :when :kb-pred/readwrite :on-invoke-event [:board.mindmap.state/select-mindmap-tool]}
   :link {:id :tool-link :title "Link" :icon :link-20 :category :tools :shortcut "k" :when :kb-pred/readwrite
          :on-invoke-event [:board.link.state/show-add-link]}
   :section {:id :tool-section :title "Section" :icon :section-20 :category :tools :shortcut "." :when :kb-pred/readwrite
             :on-invoke-event [:board.frame.section.state/select-section-tool]}
   :task {:id :tool-task :title "Task" :icon :obj-card-outline-20 :category :tools :when :kb-pred/readwrite
          :on-invoke-event [:board.plan.task.state/select-task-tool]}
   :timer {:id :tool-timer :title "Timer" :icon :timer-20 :category :tools :when :kb-pred/readwrite
           :on-invoke-event [:board.timer.state/select-timer-tool]}
   ;; The voting tool opens the panel that starts a session (board.voting.state).
   :voting {:id :tool-voting :title "Voting" :icon :thumbs-up-20 :category :tools :when :kb-pred/readwrite
            :on-invoke-event [:board.voting.state/open-start-panel]}
   ;; Original: Z6h; shown with the workspace's sequence diagram feature.
   :sequence-diagram {:id :tool-sequence-diagram :title "Sequence diagram" :icon :obj-sequence-diagram-20 :category :tools
                      :when :kb-pred/readwrite
                      :on-invoke-event [:board.sequence-diagram.compound.tool/select-sequence-diagram-tool]}
   :table {:id :tool-table :title "Table" :icon :obj-table-20 :category :tools :shortcut "E" :when :kb-pred/readwrite
           :on-invoke-event [:board.flowchart.tools.state/select-shape-tool :table :visible? true]}
   :template {:id :tool-template :title "Template" :icon :template-20 :category :tools :shortcut "defmod-alt-T"
              :when :kb-pred/readwrite :on-invoke-event [:board.template.state/open-template-dialog]}})

(defn- upload!
  "Opens the board's hidden file input. Original: uRg."
  [vk kind]
  (attachment/open-file-input! vk kind))

(defn- upload-commands
  "Original: T6h, lTh, oTh."
  [vk]
  [{:id :tool-image :title "Upload image" :icon :image-outline-20 :category :tools :shortcut "I" :when :kb-pred/readwrite
    :on-invoke-fn #(upload! vk :image)}
   {:id :tool-attachment :title "Upload file" :icon :paperclip-20 :category :tools :when :kb-pred/readwrite
    :on-invoke-fn #(upload! vk :file)}
   {:id :tool-video :title "Upload video" :icon :obj-video-20 :category :tools :when :kb-pred/readwrite
    :on-invoke-fn #(upload! vk :file)}])

(defn- shape-commands
  "Original: I0h (G0h over H0h)."
  []
  (for [[t {:keys [tooltip shortcut icon add-menu?]}] shape-tools/shape-tools
        :when (not (false? add-menu?))]
    {:id (keyword (str "shape-" (name t))) :title tooltip :icon icon :category :shapes :shortcut (first shortcut)
     :when :kb-pred/readwrite :on-invoke-event [:board.flowchart.tools.state/select-shape-tool t :visible? true]}))

(def ^:private elements
  "The wireframe components in picker order, without those left out of the add
  menu: [type name icon shortcut aliases]. Original: CXm with $Se."
  [[:rect "Rectangle" :obj-rectangle-fill-20 "R"]
   [:button "Button" :obj-button-fill-20 "B"]
   [:link "Link" :link-text-two-tone-20]
   [:image "Image" :image-outline-20 "G"]
   [:input "Text input" :obj-text-input-short-20 "P"]
   [:avatar "Avatar" :avatar-outline-20 "V"]
   [:ellipse "Circle" :obj-circle-outline-20 "O"]
   [:checkbox "Checkbox" :check-square-outline-20]
   [:radio-button "Radio button" :obj-radio-button-20]
   [:dropdown "Dropdown" :obj-dropdown-outline-20]
   [:h-tabs "Tabs" :obj-tabs-horz-20]
   [:h-mobile-tabs "Tabs, mobile" :obj-tabs-mobile-20]
   [:v-tabs "Tabs, vertical" :obj-tabs-vert-20]
   [:textarea "Textarea" :obj-text-input-long-20]
   [:lorem-ipsum "Text, lorem" :obj-text-lorem-20]
   [:block-font "Text, block" :obj-text-block-20]
   [:slider "Slider" :obj-slider-20]
   [:progress-bar "Progress bar" :obj-progress-bar-20]
   [:overlay "Overlay" :obj-overlay-20]
   [:toggle "Switch" :obj-toggle-20 nil ["Toggle"]]
   [:tooltip "Tooltip" :obj-tooltip-20]
   [:stars "Stars" :obj-stars-20]
   [:video "Video" :obj-video-20]
   [:map "Map" :obj-map-20]
   [:tag "Tag" :obj-tag-20]])

(defn- element-commands
  "Original: I2h (G2h)."
  []
  (for [[t title icon shortcut aliases] elements]
    (cond-> {:id (keyword (str "element-" (name t))) :title title :icon icon :category :elements :shortcut shortcut
             :when :kb-pred/readwrite :on-invoke-event [:board.wireframe.element.state/select-element t :visible? true]}
      aliases (assoc :aliases aliases))))

(def ^:private frames
  "Original: $Zm with Wzf."
  [[:plain "Plain" :obj-square-outline-20]
   [:desktop "Window" :frame-browser-20]
   [:iphone-14 "iPhone" :device-apple-iphone-island-20]
   [:android "Android" :device-android-phone-20]
   [:ipad "Tablet" :device-apple-ipad-20]
   [:apple-watch "Watch" :device-apple-watch-20]])

(defn- frame-commands
  "Original: J2h over a7h."
  []
  (for [[k title icon] frames]
    {:id (keyword (str "frame-" (name k))) :title title :icon icon :category :frames :when :kb-pred/readwrite
     :on-invoke-event [:board.wireframe.frame.state/select-frame-tool :frame k]}))

(defn- object-state
  "What the object commands show of the selection. Read through r/track, so
  that the (many) tool and object commands are made again when that changes,
  not on every keystroke in a selected object."
  [vk]
  (let [objects (<sub :board.selection.state/selected-objects vk)]
    {:ids (mapv :item-id objects)
     :group-ids (mapv :item-id (filter #(= :group (get-in % [:data :object-type])) objects))
     :lockable? (boolean (some lock/lockable? objects))
     :all-locked? (boolean (and (seq objects) (every? #(get-in % [:data :locked]) objects)))
     :layout-disabled? (layout-state/layout-disabled? objects)}))

(defn- object-commands
  "Original: the object part of h7h (VRg … uSg, M0h)."
  [vk]
  (let [{:keys [ids group-ids lockable? all-locked? layout-disabled?]} @(r/track object-state vk)
        n (count ids)
        none? (empty? ids)
        can-group? (<sub :board.group.state.upd/can-group-selected? vk)
        active-group (<sub :board.group.object.state/active-group-id vk)
        fewer-than-2? (< n 2)
        fewer-than-3? (< n 3)
        reorder (fn [id title icon shortcut direction]
                  {:id id :title title :icon icon :category :object :shortcut shortcut :disabled? none?
                   :when :kb-pred/readwrite
                   :on-invoke-event [:board.selection.state/reorder-selected-objects vk direction]})
        layout (fn [id title shortcut direction icon-style]
                 (cond-> {:id id :title title :icon :layout-diagram-auto-20 :category :object :shortcut shortcut
                          :disabled? layout-disabled? :when :kb-pred/readwrite
                          :on-invoke-event [:board.layout.state/layout-objects (:file-id vk) ids direction]}
                   icon-style (assoc :icon-style icon-style)))
        align (fn [id title icon shortcut how disabled?]
                (cond-> {:id id :title title :icon icon :category :object :disabled? disabled? :when :kb-pred/readwrite
                         :on-invoke-event [:board.object.state.align/align-selected-objects vk how]}
                  shortcut (assoc :shortcut shortcut)))]
    [(reorder :object-bring-forward "Bring forward" :bring-forward-20 "defmod-]" :up)
     (reorder :object-bring-to-front "Bring to front" :bring-to-front-two-tone-20 "]" :top)
     (reorder :object-send-backward "Send backward" :send-backward-two-tone-20 "defmod-[" :down)
     (reorder :object-send-to-back "Send to back" :send-to-back-two-tone-20 "[" :bottom)
     (layout :object-autolayout-vertical "Lay out vertically" "shift-alt-v" :orientation/td {:transform "rotate(90deg)"})
     (layout :object-autolayout-horizontal "Lay out horizontally" "shift-alt-h" :orientation/lr nil)
     (align :object-align-left "Align left" :obj-align-left-20 "alt-a" :align-left fewer-than-2?)
     (align :object-center-horizontally "Center horizontally" :obj-align-center-20 "alt-h" :align-center fewer-than-2?)
     (align :object-align-right "Align right" :obj-align-right-20 "alt-d" :align-right fewer-than-2?)
     (align :object-align-top "Align top" :obj-align-top-20 "alt-w" :align-v-top fewer-than-2?)
     (align :object-center-vertically "Center vertically" :obj-align-vertical-center-20 "alt-v" :align-v-center fewer-than-2?)
     (align :object-align-bottom "Align bottom" :obj-align-bottom-20 "alt-s" :align-v-bottom fewer-than-2?)
     (align :object-distribute-horizontally "Distribute horizontally" :obj-distribute-horz-20 nil :distribute-horiz
            fewer-than-3?)
     (align :object-distribute-vertically "Distribute vertically" :obj-distribute-vert-20 nil :distribute-vert
            fewer-than-3?)
     {:id :object-group :title "Group" :icon :obj-group-20 :category :object :shortcut "defmod-g"
      :disabled? (not can-group?) :when :kb-pred/readwrite
      :on-invoke-event [:board.group.state.upd/group-selected-objects vk]}
     {:id :object-ungroup :title "Ungroup" :icon :obj-ungroup-20 :category :object :shortcut "shift-defmod-g"
      :disabled? (empty? group-ids) :when :kb-pred/readwrite
      :on-invoke-event [:board.group.state.upd/ungroup-groups vk group-ids]}
     {:id :object-enter-group :title "Enter group" :icon :obj-group-20 :category :object :shortcut "Enter"
      :disabled? (empty? group-ids)
      :on-invoke-fn (when (seq group-ids)
                      (fn []
                        (flow/dispatch :board.selection.state/unselect-objects vk)
                        (flow/dispatch :board.group.object.state/set-active-group-id vk (first group-ids))))}
     {:id :object-exit-group :title "Exit group" :icon :action-bar-exit-group-20 :category :object :shortcut "esc"
      :disabled? (nil? active-group) :on-invoke-event [:board.selection.state/select-active-group vk]}
     {:id :object-toggle-lock :title (if all-locked? "Unlock" "Lock")
      :icon (if all-locked? :lock-unlocked-20 :lock-outline-20) :category :object :shortcut "shift-l"
      :disabled? (not lockable?) :when :kb-pred/readwrite
      :on-invoke-event [:board.object.state.lock/lock-unlock-selected-objects vk]}]))

(defn- tool-and-object-commands
  "Original: h7h."
  [{:keys [file-id] :as vk}]
  (let [tasks? (<sub :task.features/tasks-in-boards? file-id)
        notes? (<sub :task.features/notes-in-boards?)
        sequence-diagrams? (<sub :workspace.state.get/feature? :sequence-diagram-objects)
        t tool-commands]
    (commands
     (concat
      [(mode-command {:id :board-diagram-mode :mode-key :flowchart :icon :mode-diagram-20 :shortcut "q"})
       (mode-command {:id :board-wireframe-mode :mode-key :wireframe :icon :mode-wireframe-20 :shortcut "w"})
       (card-mode-command (cond tasks? :tasks notes? :notes))
       (:select t) (:pan t) (:text t) (:sticky-note t) (:connector t) (:freehand t) (:icon t)
       (assoc (:stack t) :hidden? (not (or tasks? notes?)))
       (:mindmap t) (:link t)]
      (take 1 (upload-commands vk))
      [(:section t)
       (assoc (:task t) :hidden? (not tasks?))
       (:timer t)
       (:voting t)
       (assoc (:sequence-diagram t) :hidden? (not sequence-diagrams?))
       (:table t)
       (:template t)]
      (rest (upload-commands vk))
      (shape-commands)
      (element-commands)
      (frame-commands)
      (object-commands vk)))))

;; ---------------------------------------------------------------------------
;; Text (k7h)

(def ^:private block-commands
  "The block types: tag, title, icon and the typed shortcut. Original: s1h with
  DU / e3 / CU."
  [[:p "Paragraph" :text-paragraph-20 [c/mod-key "\\"]]
   [:h1 "Heading 1" :text-h1-20 ["#"]]
   [:h2 "Heading 2" :text-h2-20 ["##"]]
   [:h3 "Heading 3" :text-h3-20 ["###"]]
   [:ul "Bulleted list" :text-list-unordered-20 ["*"]]
   [:ol "Numbered list" :text-list-ordered-20 ["1."]]
   [:checklist "Checklist" :text-checklist-20 ["_"]]
   [:code-block "Code" :text-code-20 ["```"]]])

(def ^:private mark-commands
  "The marks: mark, title, icon, shortcut. Original: u1h with DU / t1h / CU."
  [[:b "Bold" :text-bold-20 [c/mod-key "B"]]
   [:i "Italic" :text-italic-20 [c/mod-key "I"]]
   [:s "Strikethrough" :text-strikethrough-20 [c/mod-key c/shift-key "X"]]
   [:code "Code" :text-code-inline-20 [c/mod-key c/shift-key "K"]]
   [:highlight "Highlight" :text-highlight-20 [c/mod-key c/shift-key "H"]]])

(def ^:private editable-blocks
  "The block types the local editor can lay out and draw."
  #{:p :h1 :h2 :h3 :ul :ol :checklist :code-block})

(defn- open-link-when-ready!
  "Opens the link menu of the editor of one of `ids` once it has mounted (a frame
  or two after editing starts). Original: PEd, which holds the callback until the
  editor is ready."
  [ids]
  (let [attempts (atom 0)]
    ((fn poll []
       (if-let [{:keys [open-link!]} (palette/editing-selection ids)]
         (open-link!)
         (when (< (swap! attempts inc) 60)
           (js/requestAnimationFrame poll)))))))

(defn- text-state
  "What the text commands show of the selection: its ids, whether they all
  take text (q: not), their common text features, alignment and block type,
  and whether their text can grow or shrink. Read through r/track, so that
  the commands are made again when that changes, not on every keystroke in
  a selected object."
  [vk]
  (let [objects (<sub :board.selection.state/selected-objects vk)
        ids (mapv :item-id objects)
        q (or (empty? ids) (not (every? object-model/supports-text? objects)))
        features (when-not q (reduce set/intersection (map palette/text-features objects)))
        can-resize? (fn [smaller?] (boolean (some #(not= (text/font-size %) (text/next-text-size % smaller? (text/font-size %))) objects)))]
    {:ids ids :q q :features features
     :align (when-not q (palette/selection-value ids vk #(get-in % [:data :style :text-align] (palette/default-text-align %))))
     :block (when-not q (let [tags (set (map text/block-tag objects))] (when (= 1 (count tags)) (first tags))))
     :can-shrink? (can-resize? true) :can-grow? (can-resize? false)}))

(defn- text-commands
  "The text commands on the selection: text size, alignment, block types,
  marks and link. Original: k7h (j1h, l1h, n1h, p1h, r1h, s1h, u1h, B1h)."
  [vk]
  (let [{:keys [ids q features align block can-shrink? can-grow?]} @(r/track text-state vk)
        no-alignment? (not (:align features))
        can-resize? (fn [smaller?] (if smaller? can-shrink? can-grow?))
        base {:category :object-content :when :kb-pred/readwrite}
        size (fn [id title icon shortcut smaller?]
               (assoc base :id id :title title :icon icon :shortcut shortcut
                      :disabled? (boolean (or q (not (can-resize? smaller?))))
                      :on-invoke-event [:board.text.state/change-text-size ids smaller?]))
        align-command (fn [id title icon a]
                        (assoc base :id id :title title :icon icon
                               :disabled? (boolean (or q no-alignment? (= align a)))
                               :on-invoke-fn #(palette/update-objects! ids :undo/set-alignment assoc-in
                                                                       [:data :style :text-align] a)))]
    (commands
     (concat
      [(size :object-content-increase-size "Increase text size" :plus-20 "alt-defmod-=" false)
       (size :object-content-decrease-size "Decrease text size" :minus-20 "alt-defmod--" true)
       (align-command :object-content-align-left "Align to left" :text-align-left-20 :left)
       (align-command :object-content-align-center "Center horizontally" :text-align-center-20 :center)
       (align-command :object-content-align-right "Align to right" :text-align-right-20 :right)]
      (for [[tag title icon shortcut] block-commands]
        (assoc base :id (keyword (str "object-content-block-" (name tag))) :title title :icon icon :shortcut shortcut
               :disabled? (boolean (or q (:no-blocks? features) (= block tag) (not (editable-blocks tag))))
               :on-invoke-fn (fn []
                               (if-let [{:keys [object-id edit!]} (palette/editing-selection ids)]
                                 (edit! [:editor.core.state.upd/set-block-tag-across-selection vk object-id tag])
                                 (flow/dispatch :board.text.state/set-block-tag ids tag)))))
      (for [[mark title icon shortcut] mark-commands]
        (assoc base :id (keyword (str "object-content-mark-" (name mark))) :title title :icon icon :shortcut shortcut
               :disabled? (boolean q)
               :on-invoke-fn #(let [objects (flow/sub (flow/db-now) :board.selection.state/selected-objects vk)]
                                (palette/toggle-mark! ids vk mark (palette/mark-active? objects ids vk mark)))))
      ;; Outside the editor the command starts editing the object (with all its text
      ;; selected) and opens the link menu once the editor is ready (PEd).
      [(assoc base :id :object-content-link :title "Link" :icon :link-20 :shortcut [c/mod-key c/shift-key "U"]
              :disabled? (boolean (or q (not= 1 (count ids))))
              :on-invoke-fn (fn []
                              (if-let [{:keys [open-link!]} (palette/editing-selection ids)]
                                (open-link!)
                                (do
                                  (flow/dispatch-sync :board.input.state/set-input-object-id (first ids) vk
                                                      :force? true :autoselect :all)
                                  (open-link-when-ready! ids)))))]))))


;; ---------------------------------------------------------------------------
;; Edit (p7h)

(defn- template-tip-commands
  "The admin's template tip tools, in templates only (qVf, vVf, uVf; the
  original has them in the page editor's menus)."
  [vk]
  (let [file-id (:file-id vk)
        ids (<sub :board.selection.state/selected-object-ids vk)
        can-set? (<sub :items.state.tip/can-set-in-file? file-id)
        can-remove? (<sub :items.state.tip/can-remove-all? file-id)
        highlight? (<sub :items.state.tip/highlight-tips-enabled?)]
    (commands
     [{:id :board-debug-highlight-chunks :title (str (if (<sub :board.debug.state.search/chunk-highlighting-active?) "Hide" "Show") " AI search chunks")
       :category :edit :icon :info-20 :hidden? (not (<sub :items.state.tip/has-set-feature?))
       :on-invoke-fn #(flow/dispatch :board.debug.state.search/set-chunk-highlighting-active
                                     (not (flow/sub @flow/app-db :board.debug.state.search/chunk-highlighting-active?)))}
      {:id :board-edit-set-template-tip :title "Set as Template Tip" :category :edit :icon :info-20
       :hidden? (not can-set?) :disabled? (empty? ids) :when :kb-pred/readwrite
       :on-invoke-fn #(doseq [id ids] (flow/dispatch :items.state.tip/toggle-tip file-id id))}
      {:id :board-edit-highlight-tips :title (str (if highlight? "Hide" "Show") " all tips in this file") :category :edit
       :icon :info-20 :hidden? (not can-set?)
       :on-invoke-event [:items.state.tip/toggle-highlight-tips-enabled]}
      {:id :board-edit-remove-tips :title "Delete template guidance" :category :edit :icon :delete-outline-20
       :hidden? (not can-remove?) :when :kb-pred/readwrite
       :on-invoke-event [:items.state.tip/remove-tips file-id]}])))

(defn- edit-commands
  "Original: p7h (h0h … F0h, V5i)."
  [vk]
  (let [undoable? (<sub :board.undo.checkpoint.state/undoable-changes?)
        redoable? (<sub :board.undo.checkpoint.state/redoable-changes?)
        selection? (boolean (not-empty (<sub :board.selection.state/selected-object-ids vk)))
        n (<sub :board.selection.state/selected-object-count vk)
        can-read? (clipboard/can-read?)
        ctx {:type :board :viewport-key vk}
        paste-as (<sub :common.clipboard.state/paste-as-options ctx)]
    [:<>
     (commands
      [{:id :board-edit-undo :title "Undo" :category :edit :icon :undo-20 :shortcut "defmod-z" :disabled? (not undoable?)
        :when :kb-pred/readwrite :on-invoke-event [:board.undo.state/undo]}
       {:id :board-edit-redo :title "Redo" :category :edit :icon :redo-20 :shortcut "shift-defmod-z"
        :disabled? (not redoable?) :when :kb-pred/readwrite :on-invoke-event [:board.undo.state/redo]}
       {:id :board-edit-copy :title "Copy" :category :edit :icon :copy-20 :shortcut "defmod-c" :disabled? (not selection?)
        :on-invoke-fn #(js/document.execCommand "copy")}
       {:id :board-edit-copy-as-png :title "Copy as PNG" :category :edit :icon :copy-as-image-20
        :shortcut "defmod-shift-c" :disabled? (not selection?)
        :on-invoke-fn #(copy-as/copy-as-image! @flow/app-db vk)}
       {:id :board-edit-copy-as-png-with-background :title "Copy as PNG with background" :category :edit
        :icon :copy-as-image-20 :disabled? (not selection?)
        :on-invoke-fn #(copy-as/copy-as-image! @flow/app-db vk :transparent? false)}
       {:id :board-edit-copy-as-png-dark :title "Copy as PNG in dark mode" :category :edit :icon :copy-as-image-20
        :disabled? (not selection?) :on-invoke-fn #(copy-as/copy-as-image! @flow/app-db vk :transparent? false :mode :dark)}
       {:id :board-edit-copy-as-png-light :title "Copy as PNG in light mode" :category :edit :icon :copy-as-image-20
        :disabled? (not selection?) :on-invoke-fn #(copy-as/copy-as-image! @flow/app-db vk :transparent? false :mode :light)}
       {:id :board-edit-copy-as-svg :title "Copy as SVG" :category :edit :icon :copy-as-svg-20 :hidden? false
        :disabled? (not selection?) :on-invoke-fn #(print-state/copy-as-svg! @flow/app-db vk)}
       {:id :board-edit-copy-as-mermaid :title "Copy as Mermaid" :category :edit :icon :copy-as-mermaid-20
        :hidden? (not (mermaid/can-export? (flow/db-now) vk)) :disabled? (not selection?)
        :on-invoke-fn #(mermaid/copy-as-mermaid! @flow/app-db vk)}
       {:id :board-edit-copy-link-to-object :title "Copy link to object" :category :edit :icon :link-to-object-20
        :shortcut "defmod-alt-shift-c" :hidden? (not (<sub :board.clipboard.state/can-copy-link-to-object? vk))
        :on-invoke-fn #(flow/dispatch-sync :board.clipboard.state/copy-link-to-object vk)}
       {:id :board-edit-cut :title "Cut" :category :edit :icon :cut-40 :shortcut "defmod-x" :disabled? (not selection?)
        :when :kb-pred/readwrite :on-invoke-fn #(js/document.execCommand "cut")}
       {:id :board-edit-paste :title "Paste" :category :edit :icon :paste-40 :shortcut "defmod-v"
        :disabled? (not can-read?) :when :kb-pred/readwrite
        :on-invoke-fn (fn []
                        (some-> (clipboard/read-content)
                                (.then #(when % (flow/dispatch :common.clipboard.state/handle-paste vk %)))))}])
     [registry/commands
      (for [{:keys [as title icon shortcut]} paste-as]
        {:id (keyword (str "paste-as-" (if (vector? as) (name (peek as)) (name as))))
         :title (str "Paste as " (if (= "Markdown" title) title (clojure.string/lower-case title)))
         :category :edit :icon icon :shortcut shortcut :disabled? (not can-read?) :when :kb-pred/readwrite
         :on-invoke-event [:common.clipboard.state/paste-as as ctx]})]
     (commands
      [{:id :board-edit-delete :title (str "Delete selected " (if (= 1 n) "object" "objects")) :category :edit
        :icon :delete-outline-20 :shortcut "delete" :disabled? (not selection?) :when :kb-pred/readwrite
        :on-invoke-fn (fn []
                        (let [ids (<sub :board.selection.state/selected-object-ids vk)]
                          (flow/dispatch :board.selection.state/delete-selected-objects vk)
                          (flow/dispatch :board.undo.state/reg-checkpoint :selected-object-ids ids :operation :undo/delete)))}
       {:id :board-edit-select-all :title "Select all" :category :edit :icon :select-all-items-20 :shortcut "defmod-a"
        :on-invoke-event [:board.selection.state/select-all vk]}])
     (template-tip-commands vk)]))

;; ---------------------------------------------------------------------------
;; View (C7h)

(defn- view-commands
  "Original: C7h."
  [vk]
  (let [selection? (boolean (not-empty (<sub :board.selection.state/selected-object-ids vk)))
        hide-cursors? (<sub :board.multiplayer.state/hide-multiplayer-setting)
        hide-grid? (<sub :board.grid.state/hide-grid? vk)]
    (commands
     [{:id :board-zoom-in :title "Zoom in" :category :view :icon :zoom-in-20 :shortcut "defmod-="
       :on-invoke-event [:board.viewport.state/zoom-in vk]}
      {:id :board-zoom-out :title "Zoom out" :category :view :icon :zoom-out-20 :shortcut "defmod--"
       :on-invoke-event [:board.viewport.state/zoom-out vk]}
      {:id :board-zoom-to-content :title "Zoom to content" :category :view :icon :zoom-to-content-20 :shortcut "1"
       :on-invoke-event [:board.viewport.state/zoom-to-content vk]}
      {:id :board-zoom-to-selection :title "Zoom to selection" :category :view :icon :zoom-to-selection-two-tone-20
       :shortcut "2" :disabled? (not selection?) :on-invoke-event [:board.selection.state/zoom-to-selection vk]}
      {:id :board-zoom-50 :title "Zoom to 50%" :icon :zoom-to-selection-two-tone-20 :category :view
       :on-invoke-event [:board.viewport.state/update-zoom vk 2]}
      {:id :board-zoom-70 :title "Zoom to 70%" :icon :zoom-to-selection-two-tone-20 :category :view
       :on-invoke-event [:board.viewport.state/update-zoom vk 1.43]}
      {:id :board-zoom-100 :title "Zoom to 100%" :icon :zoom-to-100-20 :category :view :shortcut "defmod-0"
       :on-invoke-event [:board.selection.state/reset-zoom vk]}
      {:id :board-zoom-150 :title "Zoom to 150%" :icon :zoom-to-selection-two-tone-20 :category :view
       :on-invoke-event [:board.viewport.state/update-zoom vk 0.66]}
      {:id :board-zoom-200 :title "Zoom to 200%" :icon :zoom-to-selection-two-tone-20 :category :view
       :on-invoke-event [:board.viewport.state/update-zoom vk 0.5]}
      {:id :board-show-cursors :title (if hide-cursors? "Show cursors" "Hide cursors") :category :view
       :icon :multiplayer-cursor-mix-20 :on-invoke-event [:board.multiplayer.state/set-hide-multiplayer (not hide-cursors?)]}
      {:id :board-snap-to-grid :title (if hide-grid? "Enable snap to grid" "Disable snap to grid") :category :view
       :icon :obj-snap-to-grid-20 :on-invoke-event [:board.grid.state/set-hide-grid (not hide-grid?)]}])))

;; ---------------------------------------------------------------------------
;; File (S7h, g6h, R7h)

(defn- file-commands
  "Original: S7h's own (Delete board), Z5h's Add page (file.views.cmd/add-page-commands),
  g6h (file.views.cmd/file-own-commands) and R7h's Time machine."
  [item vk]
  [:<>
   [registry/command (file-cmd/delete-command item "Delete board")]
   [file-cmd/add-page-commands item]
   [file-cmd/file-own-commands item]
   [registry/command {:id :board-version-history :title "Time machine" :category :file :icon :history-20
                      :aliases ["version history"]
                      :on-invoke-event [:board.history.state/enter-history-mode (:pane-id vk)]}]])

(defn board-commands
  "Every board command group. Original: S7h."
  [item vk]
  [:<>
   [registry/category-title :file "Board"]
   [file-commands item vk]
   [edit-commands vk]
   [tool-and-object-commands vk]
   [text-commands vk]
   [view-commands vk]])
