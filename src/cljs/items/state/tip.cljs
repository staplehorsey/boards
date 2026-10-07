(ns items.state.tip
  "Template tips: the objects of a template board that guide whoever uses it.
  An admin (the original: a user with the :set-tip-items feature) marks an
  object a tip in a template (a board in the Templates folder); the board
  highlights its tips (orange) while \"Highlight tips\" is on, and, in a board
  made from a template, \"Delete template guidance\" removes them all (the
  remove button's hover shows what goes in red). Original: items.state.tip
  (main.js:236174-236256, 457917-458021) and the commands qVf/uVf/vVf/wVf
  (main.js:282716-282767).
  The tip is the object's :tip? (b7d). The root state is {:highlight-tips-enabled?
  :remove-tips-hovered?} (c7d: q5d, u5d)."
  (:require [account.state.user]
            [app.snackbar.state :as snackbar]
            [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.undo.state :as undo]
            [items.state :as items]
            [items.state.select]
            [red.hooks :as hooks]
            [template.state :as template]
            [uni.flow :as flow]))

(defn tip?
  "Whether `object` is a tip. Original: T4d."
  [object]
  (boolean (get-in object [:data :tip?])))

(defn toggle-object-tip
  "`object` with its tip flag toggled (the key goes when off). Original: U4d."
  [object]
  (if (tip? object)
    (update object :data dissoc :tip?)
    (assoc-in object [:data :tip?] true)))

(defn tips-in
  "The tip objects of `objects` (a map by id), by id. Original: j5d."
  [objects]
  (into {} (filter (fn [[_ o]] (and (not (:deleted o)) (tip? o)))) objects))

;; ---------------------------------------------------------------------------
;; The root state (c7d, r5d)

(flow/reg-sub ::root ::root)

(flow/reg-sub ::highlight-tips-enabled?
              ;; Original: q5d.
              (fn [root] (boolean (:highlight-tips-enabled? root)))
              [::root])

(flow/reg-sub ::remove-tips-hovered?
              ;; Original: u5d.
              (fn [root] (boolean (:remove-tips-hovered? root)))
              [::root])

(defn toggle-highlight-tips-enabled
  "Original: s5d."
  [db]
  (update-in db [::root :highlight-tips-enabled?] not))

(flow/reg-event ::toggle-highlight-tips-enabled toggle-highlight-tips-enabled)

(defn set-remove-tips-hovered
  "Original: v5d, dispatched as the pointer enters and leaves its Delete template
  guidance button. Here that is a command with no hover, so nothing in the app
  dispatches the event; port-only 682 drives it."
  [db hovered?]
  (assoc-in db [::root :remove-tips-hovered?] (boolean hovered?)))

(flow/reg-event ::set-remove-tips-hovered set-remove-tips-hovered)

;; Opening another file turns the highlight off. Original: tVm, the hook
;; ::clear-highlight-tips-enabled-hook on did-select-item-hook.
(hooks/add-hook :items.state.select/did-select-item-hook ::clear-highlight-tips-enabled-hook
                (fn [db & _] (update db ::root dissoc :highlight-tips-enabled?)))

;; ---------------------------------------------------------------------------
;; Who can set and remove tips, where

(flow/reg-sub ::has-set-feature?
              ;; The :set-tip-items feature of the user (B5l, $4d): here the platform admins'.
              (fn [user] (boolean (:platform-admin user)))
              [:account.state.user/user])

(flow/reg-sub ::in-a-templates-folder?
              ;; Whether the file is a template. Original: d5d.
              (fn [item _file-id] (template/template? item))
              (fn [file-id] [:items.state/item file-id]))

(flow/reg-sub ::can-set-in-file?
              ;; Original: g5d.
              (fn [{:keys [feature? template?]}] (boolean (and feature? template?)))
              (fn [file-id] {:feature? [::has-set-feature?] :template? [::in-a-templates-folder? file-id]}))

(flow/reg-sub ::can-set?
              ;; Whether tips can be set on the object (it exists). Original: i5d.
              (fn [{:keys [can-set-in-file? item]}] (boolean (and can-set-in-file? item)))
              (fn [file-id item-id] {:can-set-in-file? [::can-set-in-file? file-id] :item [:items.state/item item-id]}))

(flow/reg-sub ::tips
              ;; The tip objects of the board, by id. Original: j5d.
              (fn [children _file-id] (tips-in children))
              (fn [file-id] [:items.state/parent-children file-id]))

(flow/reg-sub ::can-remove-all?
              ;; The tips can all go from a board that isn't a template. Original: m5d.
              (fn [{:keys [template? item tips]}] (boolean (and (not template?) item (seq tips))))
              (fn [file-id] {:template? [::in-a-templates-folder? file-id] :item [:items.state/item file-id]
                             :tips [::tips file-id]}))

(flow/reg-sub ::file-highlight-type
              ;; :remove while the remove button is hovered over a board with tips to remove,
              ;; :set while highlighting where tips can be set. Original: y5d.
              (fn [{:keys [can-remove-all? can-set? highlight? remove-hovered?]}]
                (cond (and can-remove-all? remove-hovered?) :remove
                      (and can-set? highlight?) :set))
              (fn [file-id] {:can-remove-all? [::can-remove-all? file-id] :can-set? [::can-set-in-file? file-id]
                             :highlight? [::highlight-tips-enabled?] :remove-hovered? [::remove-tips-hovered?]}))

(defn highlight-colors
  "The fill and border of the highlight of type `t`. Original: W4d and X4d."
  [t]
  (case t
    :remove {:background "#FFEFF1" :border "oklch(74% 0.162261 16)"}
    :set {:background "oklch(98% 0.0147 70)" :border "oklch(80% 0.1281 70)"}
    nil))

;; ---------------------------------------------------------------------------
;; Setting and removing

(defn toggle-tip
  "Toggles the tip flag of object `object-id` of board `file-id` and says so.
  Original: c5d with the board's toggle-file-tip (the object updated with U4d)."
  [db file-id object-id]
  (if-let [object (get-in db [:items file-id :woc :items object-id])]
    (let [set? (not (tip? object))]
      (-> (upd/update-object db (toggle-object-tip object))
          (undo/reg-checkpoint)
          (snackbar/show-success {:title (if set? "Tip set!" "Tip unset.")})))
    db))

(flow/reg-event ::toggle-tip toggle-tip)

(defn remove-tips
  "Deletes the tip objects of board `file-id` and says so. Original: K5d
  with the board's remove-file-tips (t2 with :cascade-delete-children?)."
  [db file-id]
  (let [tips (vals (tips-in (get-in db [:items file-id :woc :items])))]
    (-> (del/delete-objects db tips :cascade-delete-children? true)
        (undo/reg-checkpoint)
        (snackbar/show-success {:title "Tips removed! Undo with Ctrl+Z"}))))

(flow/reg-event ::remove-tips remove-tips)
