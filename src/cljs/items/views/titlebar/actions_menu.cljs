(ns items.views.titlebar.actions-menu
  "The item actions menu under the titlebar's chevron, and the item info
  panel. Original: items.views.titlebar.actions-menu and .info (O3h, I3h,
  H3h, L3h, F3h, A3h, s3h, z3h, o3h; main.js:343770-344010, 503440-503600)
  and the file menu content (main.js:505589-505680)."
  (:require [account.avatar.state]
            [ai.chat.state]
            [items.removed.views :as removed]
            [items.state.pinlist.leave :as leave]
            [app.api :as api]
            [app.snackbar.state]
            [app.views.snacks :as snacks]
            [board.contextbar.views.controls :as controls]
            [board.multiplayer.api]
            [clojure.string :as str]
            [common.avatar :as avatar]
            [common.menu :refer [menu-item menu-separator submenu]]
            [common.shortcut]
            [file.model :as file]
            [goog.i18n.DateTimeFormat]
            [items.model :as model]
            [items.state]
            [items.state.access]
            [items.state.ops]
            [items.state.ops.copy]
            [items.state.pinlist :as pinlist]
            [items.state.select]
            [items.sync.state]
            [items.url]
            [items.views.copy-move :as copy-move]
            [local.portability :as portability]
            [local.sample :as sample]
            [local.sync-views :as sync-views]
            [template.state :as template]
            [local.tour :as tour]
            [multipage.state :as multipage]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(def actions-menu-id
  "Original: Q3h."
  (str (gensym "actions-menu")))

(def info-id
  "Original: v3h."
  (str (gensym "get-info")))

(def info-shortcut
  "Original: E3h."
  "shift-defmod-i")

;; ---------------------------------------------------------------------------
;; Menu items

(defn- plural [n one many] (str n " " (if (= 1 n) one many)))

(defn- favorite-item
  "Adds the item to the user's favorites, or takes it out (with a snackbar),
  where favorites exist: for signed-in users of a server. Original: chi."
  [item]
  (when (<sub :items.state.pinlist/can-favorite? (:item-id item))
    (let [in? (<sub :items.state.pinlist/item-in-favorites? (:item-id item))]
      [menu-item {:icon (if in? :obj-star-outline-remove-20 :obj-star-outline-20)
                  :title (str (if in? "Remove from " "Add to ") pinlist/title)
                  :container-props {:data-wc :favorite-menu-item}
                  :on-click #(flow/dispatch :items.state.pinlist/toggle-favorite (:item-id item))}])))

(defn- copy-link
  "Original: qUf (with jUf, the item's labeled URL)."
  [item]
  (let [url (<sub :items.url/labeled-url item)]
    [menu-item {:icon :link-20
                :title "Copy link"
                :on-click (fn []
                            (some-> js/navigator .-clipboard (.writeText url))
                            (flow/dispatch :app.snackbar.state/show-snackbar
                                           {:title "Link copied to clipboard" :icon :check-square-outline-20
                                            :icon-color "oklch(73% 0.108778 184)"}))}]))

(defn- get-info
  "Original: F3h."
  [{:keys [item toggle-get-info]}]
  [menu-item {:title (str "Get " (model/item-type-name item) " info") :icon :info-20
              :shortcut (vec (common.shortcut/key-labels info-shortcut))
              :on-click toggle-get-info}])

(defn- delete-item
  "Original: jhi."
  [item]
  (when (<sub :items.state.access/can-delete? (:item-id item))
    [menu-item {:title (str "Delete " (model/item-type-name item))
                :icon :delete-outline-20
                :container-props {:data-wc :delete-file-menu-item}
                :danger? true
                :on-click (fn []
                            (flow/dispatch-sync :items.state.ops/remove-item
                                                @(flow/subscribe :items.state/item (:item-id item))))}]))

(defn leave-item
  "A guest gives back a board or folder shared with them. Original: dhi (and qSe
  in the navbar's menu)."
  [item]
  (when (<sub ::leave/can-leave-item? (:item-id item))
    [menu-item {:title (str "Leave " (model/item-type-name item))
                :icon :exit-right-20
                :container-props {:data-wc :leave-item-menu-item}
                :on-click #(leave/confirm-leave! item)}]))

(defn- move-to
  "Opens the destination picker (items.views.copy-move). Original: q5h."
  [{:keys [item push-menu]}]
  (when (<sub :items.state.access/can-move? (:item-id item))
    [menu-item {:title "Move to..." :icon :move-to-20
                :on-click (fn [^js e]
                            (.stopPropagation e)
                            (push-menu {:type :items.views.copy-move/overflow-move}))}]))

(defn- copy-to
  "Original: n5h."
  [{:keys [item push-menu]}]
  (when (<sub :items.state.access/can-copy? (:item-id item))
    [menu-item {:title "Copy to..." :icon :copy-20
                :on-click (fn [^js e]
                            (.stopPropagation e)
                            (push-menu {:type :items.views.copy-move/overflow-copy}))}]))

(defn save-as-template
  "Saves a copy of a board as a template (template.state). Original: the Save
  as template item (PAg)."
  [item]
  ;; Only with a server: the local app's file menu is the original's, which has no such item;
  ;; the local editions (outside parity runs) say a server does it (local.sync-views).
  (when (and (= :board (file/file-type item)) (not (template/template? item)))
    (cond
      (api/server-mode?)
      [menu-item {:title "Save as template" :icon :template-20
                  :container-props {:data-wc :save-template-menu-item}
                  :on-click #(flow/dispatch :template.state/save-as-template (:item-id item))}]
      (sync-views/enabled?)
      [menu-item {:title "Save as template…" :icon :template-20
                  :container-props {:data-wc :save-template-local-menu-item}
                  :on-click #(sync-views/prompt! :templates (:item-id item))}])))

(defn export-item
  "Saves a board or folder, with everything in it, as a `.boards` file
  (local.portability)."
  [item]
  [menu-item {:title (str "Export " (model/item-type-name item) "…")
              :icon :download-20
              :container-props {:data-wc :export-boards-menu-item}
              :on-click #(portability/export! (:item-id item))}])

(defn import-item
  "Imports a `.boards` file (or a legacy backup) into folder `item`."
  [item]
  (when (<sub :items.state.access/can-write-content? (:item-id item))
    [menu-item {:title "Import into folder…"
                :icon :download-20
                :container-props {:data-wc :import-boards-menu-item}
                :on-click #(portability/import! (:item-id item))}]))

(defn local-backup-menu
  "The local library's save status, export and import, in My boards' menus,
  then the sample board and the tour (local.sample, local.tour).
  The reference build's localBackupMenu (src/bridge.js, over NRi, H3h
  :section and context-menu* [:navbar :section]), with `.boards` files."
  []
  (let [selected (<sub :items.state/item (<sub :items.state.select/item-id))
        action (fn [title wc on-click]
                 [menu-item {:title title :icon :download-20 :container-props {:data-wc wc} :on-click on-click}])]
    [:<>
     [menu-item {:title @portability/save-status :disabled? true}]
     [menu-separator]
     (when (and (= :file (:item-type selected)) (= :board (file/file-type selected)))
       [action "Export this board" :export-board-menu-item #(portability/export! (:item-id selected))])
     [action "Export all boards" :export-all-menu-item #(portability/export!)]
     [action "Import boards…" :import-boards-menu-item #(portability/import!)]
     ;; What a server adds (local.sync-views): not in parity runs.
     (when (sync-views/enabled?)
       [:<>
        [menu-separator]
        [menu-item {:title "Sync with a server…" :icon :exit-right-up-20
                    :container-props {:data-wc :sync-server-menu-item} :on-click sync-views/show-sync!}]
        [menu-item {:title "Invite people…" :icon :person-add-outline-20
                    :container-props {:data-wc :invite-local-menu-item} :on-click #(sync-views/prompt! :invite)}]
        [menu-item {:title "AI agents (MCP)…" :icon :ask-ai-outline-20
                    :container-props {:data-wc :mcp-local-menu-item} :on-click #(sync-views/prompt! :ai)}]])
     [menu-separator]
     (when (sample/available?)
       [menu-item {:title "Open the sample board" :icon :template-20
                   :container-props {:data-wc :open-sample-menu-item} :on-click #(sample/open!)}])
     [menu-item {:title "Take the tour" :icon :question-mark-20
                 :container-props {:data-wc :tour-menu-item} :on-click #(tour/start!)}]]))

(defmulti file-type-menu-content*
  "Extra actions for a file type (a board's color theme…). Original:
  file-type-menu-content* (Sfn)."
  (fn [{:keys [item]}] (file/file-type item)))

;; The board's color theme action (nhi) is theme.editor.views, with `hide-cursors-entry` (phi)
;; and `export-tasks` (shi).
(defmethod file-type-menu-content* :default [_] nil)

(defn export-tasks
  "A submenu of the board's menu that downloads its tasks as a CSV file, with
  or without their comments: /api/task-export.fetch (docs/SERVER.md), which the
  server answers as an attachment. For boards with tasks (a task container),
  with a server. Original: shi with qhi."
  [{:keys [item]}]
  (when (and (api/server-mode?) (file/task-container-id item))
    (let [workspace-id (<sub :workspace.state.get/active-workspace-id)
          download! (fn [comments?]
                      (.assign js/location (str "/api/task-export.fetch?workspace-id=" workspace-id
                                                "&project-id=" (:item-id item) "&include-comments=" comments?)))]
      [:<>
       [menu-separator]
       [submenu {:title "Export tasks" :icon :download-20 :container-props {:data-wc :export-tasks-menu-item}}
        [menu-item {:title "Tasks" :icon :check-square-outline-20
                    :container-props {:data-wc :export-tasks-item} :on-click #(download! false)}]
        [menu-item {:title "Tasks with comments" :icon :comment-outline-20
                    :container-props {:data-wc :export-tasks-comments-item} :on-click #(download! true)}]]])))

;; The board's setting hides the others' cursors for everyone. Original: pWc's input from KWc.
(flow/reg-sub ::hide-cursors-for-everyone? (fn [item] (boolean (get-in item [:data :hide-cursors?])))
              (fn [file-id] [:items.state/item file-id]))
(flow/reg-multi-sub-input :board.multiplayer.api/force-hide-cursors? ::hide-cursors-for-everyone
                          (fn [vk] [::hide-cursors-for-everyone? (:file-id vk)]))

(defn hide-cursors-entry
  "Hide or show everyone's cursors on the board, kept as the board's :hide-cursors? (the
  multiplayer module then hides them for all viewers). Shown to people who can edit a board
  that other people can open, so with a server only. Original: phi (IWc, KWc, LWc)."
  [{:keys [item]}]
  (when (and (<sub :app.api/server-mode?) (= :readwrite (:access item)))
    (let [hidden? (boolean (get-in item [:data :hide-cursors?]))]
      [menu-item {:title [[:<> (if hidden? "Show cursors" "Hide cursors") [:span {:class "us-0667affb"} " (for everyone)"]]]
                  :icon :multiplayer-cursor-outline-20
                  :on-click #(flow/dispatch :items.state.ops/update-item (:item-id item)
                                            (fn [item] (assoc-in item [:data :hide-cursors?] (not hidden?))))}])))

(defmulti item-type-menu-content*
  "The actions for an item type. Original: item-type-menu-content* (H3h)."
  (fn [{:keys [item]}] (:item-type item)))

(defmethod item-type-menu-content* :default [props] [get-info props])

(defn page-type-items
  "The kinds of page as menu rows, which call `on-pick` with the type; Ask
  agent... shows where the agent is. Original: X5h (W5h rows of v5h)."
  [on-pick]
  (let [agent? (<sub :ai.chat.state/ask-agent-available?)]
    (into [:<>]
          (for [{:keys [type title icon]} multipage/page-types
                :when (or agent? (not= :ask-agent type))]
            ^{:key type}
            [menu-item {:icon icon :title title :container-props {:data-wc (str "add-" (name type) "-page")}
                        :on-click #(on-pick type)}]))))

(defn add-page-menu
  "Add page: a page beside this one in its tabbed folder, in this tabbed
  folder, or, for a board or doc elsewhere, a new tabbed folder around it
  with the page. Shown in the item's own menu (not a tab's) where the
  workspace has the feature. Original: Y5h (U5h)."
  [{:keys [item menu]}]
  (when (and (:active? menu) (<sub :multipage.state/add-page-enabled?))
    (when-let [[event id] (<sub :multipage.state/add-page-target (:item-id item))]
      [:<>
       [:div {:data-wc "add-page-submenu"}
        [submenu {:title "Add page" :icon :add-square-outline-20 :menu-style {:min-width 200}}
         [page-type-items #(flow/dispatch event id %)]]]
       [menu-separator]])))

;; Original: H3h :file. Items for features the local library doesn't have
;; render nothing there and are left out: template defaults (Iue),
;; publishing (ghi, fhi), locking (hhi) and team homes (Rai).
(defmethod item-type-menu-content* :file [{:keys [item] :as props}]
  (let [doc-or-board? (#{:page :board} (file/file-type item))]
    [:<>
     [add-page-menu props]
     (when doc-or-board? [copy-link item])
     [get-info props]
     (when-not (= :defaults (file/file-type item))
       [:<>
        [menu-separator]
        [move-to props]
        [copy-to props]
        [save-as-template item]
        [menu-separator]
        [export-item item]
        [menu-separator]
        [file-type-menu-content* props]
        [menu-separator]
        [menu-separator]
        [favorite-item item]
        (when-not doc-or-board? [copy-link item])
        [menu-separator]
        [delete-item item]
        [leave-item item]
        [menu-separator]
        ;; Original: ahi.
        [removed/menu-row item (if (= :page (file/file-type item)) "Show deleted nested files" "Show deleted files")]])]))

;; Original: H3h :folder.
(defmethod item-type-menu-content* :folder [{:keys [item] :as props}]
  [:<>
   [add-page-menu props]
   [copy-link item]
   [get-info props]
   [menu-separator]
   [move-to props]
   [copy-to props]
   [menu-separator]
   [export-item item]
   [import-item item]
   [menu-separator]
   [delete-item item]
   [leave-item item]])

;; Original: H3h :multipage: Add page (Y5h), Move and Copy, the favorite (chi), the deleted
;; pages and Leave (dhi) or Delete.
(defmethod item-type-menu-content* :multipage [{:keys [item menu] :as props}]
  [:<>
   [add-page-menu props]
   [move-to props]
   [copy-to props]
   [menu-separator]
   [favorite-item item]
   [menu-separator]
   (when (:active? menu) [removed/menu-row item "Show deleted pages"])
   [leave-item item]
   [delete-item item]])

;; The private section (My boards): the local backup menu, as the reference
;; build's H3h :section. Trashed files (ahi) aren't ported.
(defmethod item-type-menu-content* :section [_]
  [local-backup-menu])
(defmulti menu*
  "A menu of the actions menu stack, by :type. Original: menu* (L3h)."
  (fn [{:keys [menu]}] (:type menu)))

(defmethod menu* :default [{:keys [class style close-menu] :as props}]
  ;; Original: I3h.
  [controls/popover {:class (cx (css :max-height :inherit :min-width "250px" :overflow-y :auto) class)
                     :style style
                     :on-click close-menu}
   [item-type-menu-content* props]])

;; ---------------------------------------------------------------------------
;; The destination picker in the menu stack. Original: L3h
;; :items.views.copy-move/overflow-copy and overflow-move (main.js:503818).

(defn- overflow-picker
  "Original: l5h."
  [{:keys [item action] :as props}]
  (let [parent (when (= action :copy) (<sub :items.state/parent-item item))]
    [copy-move/picker (assoc props
                   :action-f (fn [target]
                               (when-let [item @(flow/subscribe :items.state/item (:item-id item))]
                                 (case action
                                   :copy (flow/dispatch-sync :items.state.ops.copy/copy-item item (:item-id target)
                                                             :select? true)
                                   :move (flow/dispatch-sync :items.state.ops/move-item item (:item-id target)))))
                   :exclude-parent-ids #{(:item-id item)}
                   :excluded-ancestor-ids #{(:item-id item)}
                   :show-on-top (when (copy-move/show-on-top? parent) parent))]))

(defmethod menu* :items.views.copy-move/overflow-copy [{:keys [item close-menu style]}]
  [overflow-picker {:item item :action :copy :title "Copy to" :style style :on-close close-menu}])

(defmethod menu* :items.views.copy-move/overflow-move [{:keys [item close-menu style]}]
  [overflow-picker {:item item :action :move :title "Move to" :style style :on-close close-menu}])

(defn actions-menu
  "The menu stack, starting with the item's actions. Original: O3h."
  [{:keys [id item active? close-menu toggle-get-info class style initial-menu]}]
  (r/with-let [menus (r/atom (cond-> [{:type (:item-type item)}] initial-menu (conj initial-menu)))]
    (let [menu (peek @menus)]
      [:div {:id id}
       ^{:key (:type menu)}
       [menu* {:item item
               :class (cx (css :position :relative) class)
               :style style
               :menu (assoc menu :active? active?)
               :close-menu close-menu
               :push-menu #(swap! menus conj %)
               :pop-menu (fn [] (swap! menus pop) (when (empty? @menus) (close-menu)))
               :toggle-get-info toggle-get-info}]])))

;; ---------------------------------------------------------------------------
;; Info panel

(def ^:private date-format (delay (goog.i18n.DateTimeFormat. "MMM dd, yyyy")))

(defn- label
  "Original: r3h."
  [{:keys [class style]} & children]
  (into [:div {:class (cx (css :text-transform :uppercase :font-size "11px" :letter-spacing "1px"
                               :color (v :fg-subtler-elevated))
                          class)
               :style style}]
        children))

(defn- timestamp
  "Original: q3h."
  [t]
  (when t
    (let [hours (/ (js/Math.abs (- (js/Date.now) (.valueOf t))) 1000 60 60)]
      [snacks/time-el {:unix-timestamp t
                       :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400
                                       :line-height 1 "us-e5736bec")
                                  (css :color (v :fg-subtle-elevated) :margin-left "10px"))}
       (if (< hours 24)
         (<sub ::snacks/humanize t)
         (.format @date-format (js/Date. (.valueOf t))))])))

(defn- user-stat
  "Who created or last changed the item, and when. Original: s3h."
  [{:keys [label-text user-id t]}]
  (when (and t user-id)
    (when-let [avatar (<sub :account.avatar.state/user-avatar user-id)]
      [:div {:class (cx (css :display :block :border-radius "3px") (css :text-align :left :color (v :fg-base-elevated)))}
       [label {:class (css :padding-top "5px" :padding-inline "10px" :padding-bottom "2px")} label-text]
       [:div {:class (css :display :flex :align-items :center :padding-inline "10px" :padding-bottom "10px")}
        [avatar/avatar {:avatar avatar :size 28 :class "us-f24a24a4"}]
        [:div {:class (css :display :flex :flex-direction :column :overflow :hidden)}
         [:div {:class (css :margin-left "10px" :overflow :hidden :text-overflow :ellipsis)} (:name avatar)]
         [timestamp t]]]])))

(defn- stat-box
  "Original: w3h."
  [& children]
  (into [:div {:class (css :background-color (v :bg-inset-elevated) :border-radius "3px" :display :flex
                           :flex-direction :column)}]
        children))

(defn- stats
  "Original: KNi."
  [& children]
  [:div {:class (css :background-color (v :bg-inset-elevated) :border-radius "3px")}
   (into [:div {:class (css :padding-bottom "10px")}
          [label {:class (css :padding-top "5px" :padding-inline "10px")} "Stats"]]
         children)])

(defn- stat
  "Original: ldi."
  [& children]
  (into [:div {:data-wc :stats-item :class (css :padding-top "5px" :padding-inline "10px")}] children))

(defn- count-children [db parent-id pred]
  (count (filter #(and (pred %) (not (:deleted %))) (vals (items.state/children db parent-id)))))

(flow/reg-sub ::children-count (fn [db parent-id pred] (count-children db parent-id pred)))

(defmulti item-stats*
  "Counts shown in the info panel, by item type. Original: item-stats* (z3h)."
  (fn [item] (:item-type item)))
(defmethod item-stats* :default [_] nil)

(defmulti file-stats*
  "Original: file-stats* (egn)."
  file/file-type)
(defmethod file-stats* :default [_] nil)
;; Original: egn :board. Backlinks (fhj) need the server.
(defmethod file-stats* :board [item]
  [stats [stat (plural (<sub ::children-count (:item-id item) #(= :object (:item-type %))) "object" "objects")]])

(defmethod item-stats* :file [item] [file-stats* item])

;; Original: z3h :multipage (its pages, and the folders in it).
(defmethod item-stats* :multipage [item]
  (let [files (<sub ::children-count (:item-id item) #(= :file (:item-type %)))
        folders (<sub ::children-count (:item-id item) #(= :folder (:item-type %)))]
    [stats [stat (plural files "file" "files")]
     (when (pos? folders) [stat (plural folders "folder" "folders")])]))

;; Original: z3h :folder.
(defmethod item-stats* :folder [item]
  (let [files (<sub ::children-count (:item-id item) #(= :file (:item-type %)))
        folders (<sub ::children-count (:item-id item) #(= :folder (:item-type %)))]
    [stats [stat (plural files "file" "files")]
     (when (pos? folders) [stat (plural folders "folder" "folders")])]))

(defn- sync-icon
  "Original: m3h."
  [saving?]
  [:svg {:fill-rule :evenodd :clip-rule :evenodd :stroke-linejoin :round :width 20 :viewBox "0 0 20 20"
         :stroke-linecap :round :stroke-width 1.5
         :class (cx (css :flex-shrink 0) (when saving? (css :animation "2s linear infinite us-5f13f730")))
         :height 20}
   (if saving?
     [:g
      [:path {:d "M7.15918 7.17184C8.78243 5.60939 11.3332 5.60939 12.8985 7.17184C13.1451 7.41798 13.3602 7.69551 13.5349 8"
              :stroke "currentColor" :fill :none}]
      [:path {:d "M12.7828 12.8427C12.0292 13.595 10.9857 14 9.94214 14C8.89862 14 7.91308 13.6528 7.10145 12.8427C6.87108 12.6127 6.66818 12.3553 6.50001 12.0742C6.48532 12.0496 6.47091 12.0249 6.45676 12"
              :stroke "currentColor" :fill :none}]
      [:path {:d "M14.9832 10.4115L14.9811 13.6262C14.9808 13.9554 14.5934 14.1378 14.3325 13.9315L11.1434 11.4091C10.8826 11.2028 10.9805 10.7914 11.3073 10.7205L14.4985 10.0281C14.7475 9.97413 14.9833 10.1607 14.9832 10.4115Z"
              :fill "currentColor"}]
      [:path {:d "M5.01676 9.60941L5.01888 6.3947C5.01909 6.06552 5.40659 5.88309 5.66741 6.08938L8.85655 8.61175C9.11737 8.81804 9.01945 9.2295 8.69267 9.3004L5.50142 9.99273C5.25246 10.0467 5.0166 9.8602 5.01676 9.60941Z"
              :fill "currentColor"}]]
     [:g
      [:path {:d "M16 10a6 6 0 11-12 0 6 6 0 0112 0z" :fill "currentColor"}]
      [:path {:d "M12.529 7.146c.472.286.621.9.334 1.37l-2.445 4.005a1 1 0 01-1.47.268l-2.106-1.64a.996.996 0 01-.173-1.4c.34-.434.968-.512 1.403-.173l1.222.95 1.86-3.047c.288-.47.903-.62 1.375-.333z"
              :class (css :fill (v :bg-menu-elevated))}]])])

(defn- sync-status
  "Original: o3h."
  []
  (let [saving? (<sub :items.sync.state/any-sync-out-in-progress?)]
    [:div {:class (css :display :flex)}
     [sync-icon saving?]
     [:span {:class (css :flex-grow 1 :margin-left "4px")} (if saving? "Saving…" "Changes saved")]]))

(defn info-panel
  "Original: A3h."
  [{:keys [item style no-header?]}]
  [controls/popover {:id info-id
                     :class (css :width "250px" :display :flex :flex-direction :column :row-gap "10px" :white-space :nowrap
                                 :position :relative)
                     :style (assoc style :padding 15)}
   (when-not no-header?
     [:div {:class (css :font-size "14px" :font-weight 500 :letter-spacing "1px" :text-transform :uppercase
                        :color (v :fg-subtlest-elevated) :margin-block "-4px")}
      (str (str/capitalize (model/item-type-name item)) " info")])
   (let [created-by (get-in item [:data :created-by])
         updated-by (or (get-in item [:data :updated-by]) created-by)]
     (when (or created-by updated-by)
       [:<>
        [stat-box [user-stat {:label-text "Created by" :user-id created-by :t (:created item)}]]
        [stat-box [user-stat {:label-text "Last modified by" :user-id updated-by
                              :t (or (get-in item [:data :updated]) (:created item))}]]]))
   [item-stats* item]
   [sync-status]])
