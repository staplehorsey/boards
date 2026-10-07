(ns page.table.menu
  "The menu behind the More button of the bar of a table in a doc: the same
  rows as a board table's menu of selected cells (the clipboard, rows and
  columns to insert, Remove), working on the table's own items. Original:
  the table's context menu (vVi) in a page, context-menu* for the table."
  (:require [app.context-menu.views :as context-menu]
            [board.canvas.views.contextmenu :as board-menu]
            [board.contextbar.views.controls :as c]
            [common.menu :refer [menu-item menu-separator]]
            [editor.selection.plugin.contextbar.formatting.state]
            [editor.spelling.settings]
            [common.table.selection.state :as selection]
            [common.table.state.table :as table-state]
            [page.table.clipboard]
            [uni.flow :as flow :refer [<sub]]))

(defn- paste!
  "Pastes what the clipboard holds into the cells from the selected one on."
  [table-id]
  (-> (board-menu/read-clipboard)
      (.then (fn [data] (when data (flow/dispatch :page.table.clipboard/paste table-id data))))
      (.catch (fn [_] nil))))

(defmethod context-menu/context-menu* ::menu [{:keys [props]}]
  (let [{:keys [table-id]} props
        sel (<sub ::selection/selection table-id)
        table (table-state/table @flow/app-db table-id)]
    (when (and sel table)
      [board-menu/table-menu-content table-id table sel #(paste! table-id)])))

(defmethod context-menu/context-menu* ::block [{:keys [props]}]
  ;; The table as a block of the page: the link to it, and the spelling settings.
  (let [{:keys [table-id file-id]} props]
    [:div {:class "us-3a3f5b78"}
     [menu-item {:title "Copy link to block" :icon :link-to-object-20 :shortcut [c/mod-key c/alt-key c/shift-key "C"]
                 :on-click #(flow/dispatch :editor.selection.plugin.contextbar.formatting.state/copy-link-to-block
                                           {:file-id file-id :page? true} file-id [table-id 0] [table-id 0])}]
     [menu-separator]
     [menu-item {:title "Spelling settings" :icon :obj-sliders-vert-20
                 :on-click #(flow/dispatch :editor.spelling.settings/open)}]]))
