(ns file.views.cmd
  "A file's commands, by file type. Original: file.views.cmd
  (file-commands*, Zen; main.js:503855-503906), with the default commands of
  a file (h6h) and the groups both h6h and a board's S7h share: Delete (TAg),
  Move to and Copy to (c6h, registered by the item's more menu,
  items.views.titlebar) and the file's own commands (g6h)."
  (:require [app.api :as api]
            [app.snackbar.state]
            [board.template.state]
            [command.registry :as registry]
            [file.model :as file]
            [items.model :as items-model]
            [items.removed.state]
            [items.state.access]
            [items.state.ops]
            [items.url]
            [items.views.cmd :as cmd]
            [search.state.combined-menu]
            [template.state]
            [uni.flow :as flow :refer [<sub]]))

(defn delete-command
  "The Delete command of a file, titled `title`. Original: TAg."
  [{:keys [item-id] :as item} title]
  {:id :delete-item :title title :icon :delete-outline-20 :category :file
   :disabled? (not (<sub :items.state.access/can-delete? item-id))
   :on-invoke-event [:items.state.ops/remove-item item]})

(defn file-own-commands
  "Search in this file, Save and Insert template, Open in new tab and Copy
  link. Original: g6h (aPd, PAg, kYf, VAg and XAg)."
  [{:keys [item-id] :as item}]
  (let [server? (api/server-mode?)
        can-insert? (and (<sub :app.api/logged-in?) (<sub :board.template.state/show-pri-tool?))]
    [registry/commands
     [{:id :file-find :title (str "Search in this " (items-model/item-type-name item) "…") :category :file
       :icon :search-20 :aliases ["find"] :shortcut "defmod-f"
       :on-invoke-event [:search.state.combined-menu/open-file-search item-id]}
      {:id :file-save-as-template :title "Save as template" :category :file :icon :template-20
       :hidden? (or (not server?) (<sub :template.state/is-template? item-id))
       :on-invoke-event [:template.state/save-as-template item-id]}
      {:id :file-insert-template :title "Insert template" :category :file :icon :template-20
       :disabled? (not can-insert?)
       :on-invoke-event [:board.template.state/open-template-dialog]}
      ;; Original: GNi ("Show deleted files" / "Hide deleted files", the removed-items aside).
      {:id :show-deleted-files :title (if (<sub :items.removed.state/open? item-id) "Hide deleted files" "Show deleted files")
       :category :view :icon :delete-outline-20 :disabled? (not= :readwrite (:access item))
       :on-invoke-event [:items.removed.state/toggle item-id]}
      {:id :file-open-in-new-tab :title "Open in new tab" :category :file :icon :exit-right-up-20
       :on-invoke-fn #(js/window.open (flow/<sub :items.url/labeled-url item) "_blank")}
      {:id :file-copy-link :title "Copy link" :category :file :icon :link-20
       :on-invoke-fn (fn []
                       (some-> js/navigator .-clipboard (.writeText (flow/<sub :items.url/labeled-url item)))
                       (flow/dispatch :app.snackbar.state/show-snackbar
                                      {:title "Link copied to clipboard" :icon :check-square-outline-20
                                       :icon-color "oklch(73% 0.108778 184)"}))}]]))

(defmulti file-commands*
  "Original: file-commands*."
  (fn [item] (file/file-type item)))

;; Original: h6h.
(defmethod file-commands* :default [item]
  [:<>
   [registry/category-title :file "File"]
   [registry/command (delete-command item "Delete file")]
   [file-own-commands item]])

(defmethod cmd/commands* :file [item] [file-commands* item])
