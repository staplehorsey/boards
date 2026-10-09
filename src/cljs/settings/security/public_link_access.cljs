(ns settings.security.public-link-access
  "The workspace's public link access, for its admins (Settings → General):
  editors may share files by link with people outside the workspace and embed
  them, or every link of the workspace is off. Original: $7i, the Security
  settings' \"Public link access\" (options Z7i, [:public
  :workspace-external-links])."
  (:require [common.select :as select]
            [items.share.state :as state]
            [reagent.core :as r]
            [settings.layout :as l]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private body-class
  (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4 "us-f3b60761"))

(defn link-access-setting
  "A settings section: its heading, what it does, and the original's select."
  []
  (r/with-let [_ (flow/dispatch ::state/load-link-access)]
    [l/section
     [:div {:data-wc :link-access-setting}
      [l/heading {} "Public link access"]
      [:p {:class (cx body-class (css :color (v :fg-subtle) :margin-bottom "8px"))}
       "Public link access allows workspace members to share individual files with people who are not part of the "
       "workspace as well as embedding files into external web pages and apps."]
      [:p {:class (cx body-class (css :color (v :fg-subtle) :margin-bottom "12px"))}
       "Even when public link access for a file is enabled, the file will not be accessible by people outside the "
       "workspace unless they have the file link."]
      [select/select {:value (or (<sub ::state/link-access) "allowed") :aria {:aria-label "Public link access"}
                      :style {:max-width "360px"}
                      :options [{:value "allowed" :label "Allow editors to enable for individual files"}
                                {:value "disabled" :label "Disabled for all files"}]
                      :on-change #(flow/dispatch ::state/set-link-access %)}]]]))
