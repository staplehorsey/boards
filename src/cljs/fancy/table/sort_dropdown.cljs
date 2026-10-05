(ns fancy.table.sort-dropdown
  "The sort options menu of a table header: the fields in their option
  groups, the current one checked. Original: context-menu*
  :fancy.table.sort-dropdown/sort-dropdown and iej (main.js:346694,
  504718-504827)."
  (:require [app.context-menu.views :as context-menu]
            [common.menu :refer [menu-item menu-separator]]))

(defn- option-groups
  "The field keys by option group, in order. Original: iej."
  [fields]
  (partition-by #(get-in fields [% :sort-option-group 0])
                (sort-by #(get-in fields [% :sort-option-group]) (keys fields))))

(defmethod context-menu/context-menu* ::sort-dropdown [{:keys [props]}]
  (let [{:keys [on-sort sort-mode fields]} props]
    (into [:<>]
          (interpose [menu-separator]
                     (for [group (option-groups fields)]
                       (into [:<>]
                             (for [k group
                                   :let [active? (= sort-mode k)]]
                               ^{:key (or k :manual)}
                               [menu-item {:title (get-in fields [k :sort-label])
                                           :icon (when active? :check-2-20)
                                           :on-click (fn [] (when-not active? (on-sort k)))}])))))))
