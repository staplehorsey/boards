(ns app.report.menu
  "The help menu's report row. Original: Tde."
  (:require [app.report.state]
            [common.menu :as menu]
            [uni.flow :as flow :refer [<sub]]))

(defn report-menu-item
  "Report abuse, Report... or Report an issue, as app.report.state/report-entry
  picks. Original: Tde."
  []
  (let [{:keys [title icon event]} (<sub :app.report.state/report-entry)]
    [menu/menu-item {:title title :icon icon :on-click #(apply flow/dispatch event)}]))
