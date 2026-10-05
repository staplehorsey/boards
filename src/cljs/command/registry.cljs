(ns command.registry
  "The commands of the command menu. Views register the commands that apply
  while they are mounted (`command`, `commands`); each is a map of :id :title
  :icon :category, optional :shortcut :keywords :aliases :order, :hidden? and
  :disabled? flags, a :when keyboard predicate, and either :on-invoke-event (an
  event vector) or :on-invoke-fn. Kept under :command.root/root.
  Original: command.registry (main.js:234686-234760, 457413-457481) and the
  registration hooks DV/CV, Z8d and $8d (main.js:242025-242060)."
  (:require [app.keyboard.state :as keyboard]
            [command.root :as root]
            [board.viewport.state]
            [red.react :as react]
            [uni.flow :as flow]))

(def update-root "Original: BV." root/update-root)

;; ---------------------------------------------------------------------------
;; Categories

(def categories
  "The command categories, in browse order. Original: U3d."
  [{:id :tools :title "Tools"}
   {:id :shapes :title "Shapes" :parent :tools :icon :obj-flowchart-two-tone-20}
   {:id :elements :title "Wireframe components" :parent :tools :icon :obj-wireframe-objects-20}
   {:id :frames :title "Wireframe frames" :parent :tools :icon :obj-wireframe-frames-20}
   {:id :file :title "File"}
   {:id :add-page :title "Add page" :parent :file :icon :add-square-outline-20}
   {:id :edit :title "Edit"}
   {:id :spelling :title "Spelling" :parent :edit :icon :spellcheck-20}
   {:id :spelling-language :title "Spelling language" :parent :spelling :icon :language-20}
   {:id :team :title "Team"}
   {:id :object :title "Object"}
   {:id :object-content :title "Text"}
   {:id :workspace :title "Workspace"}
   {:id :switch-workspace :title "Switch workspace" :parent :workspace :icon :arrow-switch-horizontal-20}
   {:id :view :title "View"}
   {:id :interface-color-mode :title "Interface color mode" :parent :view :icon :theme-alt-20}
   {:id :text-size :title "Text size" :parent :view :icon :font-20}
   {:id :text-width :title "Text width" :parent :view :icon :image-align-full-width-20}
   {:id :help :title "Help"}
   {:id :debug :title "Debug"}
   {:id :debug-tables :title "Tables" :parent :debug :icon :obj-table-20}])

(def top-categories "Original: T8d." (filterv (complement :parent) categories))

(defn child-categories
  "Original: V3d."
  [category-id]
  (filter #(= category-id (:parent %)) categories))

(def category-and-descendants
  "Each category's id with its subcategories' (one level down). Original: Lhe."
  (into {} (for [c categories]
             [(:id c) (conj (set (mapcat (fn [child] (cons (:id child) (map :id (child-categories (:id child)))))
                                         (child-categories (:id c))))
                            (:id c))])))

(def command-order
  "Where a command sorts within its category (else after the listed ones).
  Original: W8d."
  (into {}
        (mapcat #(map-indexed (fn [i id] [id i]) %))
        [[:board-diagram-mode :board-wireframe-mode :board-card-mode :tool-select :tool-pan :tool-text
          :tool-sticky-note :tool-connector :tool-freehand :tool-image :tool-icon :tool-stack :tool-mindmap :tool-link
          :tool-section :tool-task :tool-timer :tool-voting :tool-attachment :tool-video :tool-table
          :tool-sequence-diagram :tool-template]
         [:object-bring-forward :object-bring-to-front :object-send-backward :object-send-to-back
          :object-autolayout-vertical :object-autolayout-horizontal :object-align-left :object-center-horizontally
          :object-align-right :object-align-top :object-center-vertically :object-align-bottom
          :object-distribute-horizontally :object-distribute-vertically :object-group :object-ungroup
          :object-enter-group :object-exit-group :object-toggle-lock]
         [:object-content-increase-size :object-content-decrease-size :object-content-align-left
          :object-content-align-center :object-content-align-right :object-content-block-p :object-content-block-h1
          :object-content-block-h2 :object-content-block-h3 :object-content-block-ul :object-content-block-ol
          :object-content-block-checklist :object-content-block-code-block :object-content-mark-b
          :object-content-mark-i :object-content-mark-s :object-content-mark-code :object-content-mark-highlight
          :object-content-link :editor-text-block-p :editor-text-block-h1 :editor-text-block-h2 :editor-text-block-h3
          :editor-text-block-ul :editor-text-block-ol :editor-text-block-checklist :editor-text-block-togglelist
          :editor-text-block-table :editor-text-block-code-block :editor-text-block-callout :editor-text-quote
          :editor-text-unquote :editor-text-nest-page :editor-text-nest-board :editor-text-nest-tabbed-folder
          :editor-text-nest-folder :editor-text-workspace-link :editor-text-link :editor-text-embed-link
          :editor-text-divider-diamonds :editor-text-divider-line :editor-text-emoji :editor-text-mark-b
          :editor-text-mark-i :editor-text-mark-s :editor-text-mark-code :editor-text-mark-highlight]
         [:rename-item :change-icon :share-item :export-item :embed-item :print-item :move-item :copy-item
          :toggle-favorite :file-info :board-version-history :file-find :find-in-folder :file-save-as-template
          :file-insert-template :file-open-in-new-tab :file-copy-link :board-update-font :delete-item]
         [:add-board-page :add-doc-page :ask-agent-to-add-page :add-page-from-template :add-folder-page]
         [:editor-edit-undo :editor-edit-redo :editor-edit-copy :editor-edit-copy-markdown :editor-edit-cut
          :editor-edit-paste :board-edit-undo :board-edit-redo :board-edit-copy :board-edit-copy-as-png
          :board-edit-copy-as-png-with-background :board-edit-copy-as-png-dark :board-edit-copy-as-png-light
          :board-edit-copy-as-svg :board-edit-copy-as-mermaid :board-edit-copy-link-to-object :board-edit-cut
          :board-edit-paste :board-edit-delete :board-edit-select-all :move-selected :copy-selected :delete-selected
          :select-all]
         [:check-spelling :spelling-language :spelling-settings]
         [:toggle-navbar :interface-color-mode-whimsy :interface-color-mode-light :interface-color-mode-dark
          :interface-color-mode-system :doc-text-size-large :doc-text-size-medium :doc-text-size-small
          :doc-text-width-narrow :doc-text-width-wide :view-grid :view-list :sort-by-name :sort-by-created
          :sort-by-modified :sort-by-creator :sort-by-modifier :invert-sort :board-zoom-in :board-zoom-out
          :board-zoom-to-content :board-zoom-to-selection :board-zoom-50 :board-zoom-70 :board-zoom-100
          :board-zoom-150 :board-zoom-200 :board-show-cursors :board-snap-to-grid :board-comments-on-board
          :board-present :board-present-outline :file-comments :file-comments-resolved
          :file-comments-notifications :file-backlinks :file-deleted-files]
         [:open-ai-chat :search-everything :new-board :new-doc :new-folder :new-tabbed-folder :new-from-template
          :go-up :go-to-private :go-to-shared-with-me :go-to-teams :go-to-recent :go-to-trash :preferences
          :account-settings :workspace-settings :security-settings :file-uploads :custom-emojis :invite-people
          :manage-people :upgrade :billing :create-workspace :log-out]
         [:product-updates :go-to-x :go-to-linkedin :contact-us :report-bug :download-desktop-app]
         [:toggle-debug-sidebar :open-in-inspector :board-canvas-stats :dark-mode :export-file
          :toggle-table-all-cell-overlays :toggle-table-translucent-overlays]]))

;; ---------------------------------------------------------------------------
;; Events

(defn register
  "Original: H8d."
  [db cmd]
  (update-root db assoc-in [:commands (:id cmd)] cmd))

(defn deregister
  "Original: I8d."
  [db id]
  (update-root db update :commands dissoc id))

(flow/reg-event ::register register)
(flow/reg-event ::deregister deregister)
(flow/reg-event ::register-all (fn [db cmds] (reduce register db cmds)))
(flow/reg-event ::deregister-all (fn [db ids] (update-root db update :commands #(apply dissoc % ids))))
(flow/reg-event ::set-category-title (fn [db category-id title] (update-root db assoc-in [:category-titles category-id] title)))
(flow/reg-event ::clear-category-title (fn [db category-id] (update-root db update :category-titles dissoc category-id)))

;; ---------------------------------------------------------------------------
;; Subscriptions

(flow/reg-sub ::registered-commands :commands [:command.root/root])

(flow/reg-sub ::commands
              ;; The registered commands whose :when holds in the focused board.
              ;; Original: Q8d.
              (fn [{:keys [registered-commands viewport-key]}]
                (let [context {:viewport-key viewport-key}]
                  (into {} (filter (fn [[_ cmd]] (keyboard/holds? (:when cmd) context))) registered-commands)))
              {:registered-commands [::registered-commands]
               :viewport-key [:board.viewport.state/focused-pane-viewport-key]})

(flow/reg-sub ::command (fn [commands id] (get commands id)) [::commands])

(defn- category-visible?
  "Whether a category, or one below it, has a shown command. Original: S8d."
  [commands category-id]
  (or (some #(and (= category-id (:category %)) (not (:hidden? %))) (vals commands))
      (some #(category-visible? commands (:id %)) (child-categories category-id))))

(flow/reg-sub ::browse-all-categories
              ;; Original: U8d.
              (fn [commands] (map :id (filter #(category-visible? commands (:id %)) top-categories)))
              [::commands])

(flow/reg-sub ::category-titles :category-titles [:command.root/root])

(flow/reg-sub ::all-categories
              ;; Each category with its :items: its shown commands and visible
              ;; subcategories, in order. Original: X8d.
              (fn [{:keys [commands category-titles]}]
                (reduce (fn [acc {:keys [id] :as category}]
                          (let [category (if-let [t (get category-titles id)] (assoc category :title t) category)
                                cmds (remove :hidden? (filter #(= id (:category %)) (vals commands)))
                                subs (map (fn [c] {:id (:id c) :type :category :title (:title c) :icon (:icon c)})
                                          (filter #(category-visible? commands (:id %)) (child-categories id)))
                                items (vec (sort-by #(get % :order (get command-order (:id %) 999)) (concat cmds subs)))]
                            (if (seq items) (assoc acc id (assoc category :items items)) acc)))
                        {} categories))
              {:commands [::commands] :category-titles [::category-titles]})

(flow/reg-sub ::category (fn [categories id] (get categories id)) [::all-categories])

;; ---------------------------------------------------------------------------
;; Registering from views

(defn- use-change-count
  "A number that changes whenever `deps` stop being = to the last render's."
  [deps]
  (let [ref (react/use-ref nil)
        ^js state (or (.-current ref) (set! (.-current ref) #js {:deps deps :n 0}))]
    (when (not= deps (.-deps state))
      (set! (.-deps state) deps)
      (set! (.-n state) (inc (.-n state))))
    (.-n state)))

(defn- command* [cmd]
  (let [invoke-fn (react/use-ref nil)
        _ (set! (.-current invoke-fn) (:on-invoke-fn cmd))
        n (use-change-count ((juxt :id :disabled? :hidden? :title :icon :on-invoke-event) cmd))]
    (react/use-effect
     (fn []
       (let [id (:id cmd)]
         (flow/dispatch ::register (cond-> cmd
                                     (:on-invoke-fn cmd) (assoc :on-invoke-fn (fn [] ((.-current invoke-fn)))))
                        :quiet)
         #(flow/dispatch ::deregister id :quiet)))
     #js [n])
    nil))

(defn command
  "Registers `cmd` while mounted, again when its id, flags, title, icon or event
  change. Renders nothing. Original: DV (CV)."
  [cmd]
  [:f> command* cmd])

(defn- commands* [cmds]
  (let [n (use-change-count cmds)]
    (react/use-effect
     (fn []
       (flow/dispatch ::register-all cmds :quiet)
       #(flow/dispatch ::deregister-all (map :id cmds) :quiet))
     #js [n])
    nil))

(defn commands
  "Registers a list of commands while mounted. Original: Z8d."
  [cmds]
  [:f> commands* cmds])

(defn- category-title* [category-id title]
  (let [n (use-change-count [category-id title])]
    (react/use-effect
     (fn []
       (flow/dispatch ::set-category-title category-id title :quiet)
       #(flow/dispatch ::clear-category-title category-id :quiet))
     #js [n])
    nil))

(defn category-title
  "Renames a category while mounted. Original: $8d."
  [category-id title]
  [:f> category-title* category-id title])
