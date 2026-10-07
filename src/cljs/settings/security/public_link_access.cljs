(ns settings.security.public-link-access
  "The workspace's public link access, for its admins (Settings → General):
  editors may share files by link with people outside the workspace and embed
  them, or every link of the workspace is off. Original: $7i, the Security
  settings' \"Public link access\" (options Z7i, [:public
  :workspace-external-links])."
  (:require [items.share.state :as state]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn link-access-setting []
  (r/with-let [_ (flow/dispatch ::state/load-link-access)]
    [:div {:data-wc :link-access-setting :style {:margin-bottom "20px"}}
     [:h3 {:style {:margin "0 0 12px" :font-size "16px" :font-weight 600}} "Public link access"]
     [:p {:style {:margin "4px 0 8px" :opacity 0.7 :font-size "13px"}}
      "Public link access allows workspace members to share individual files with people who are not part of the "
      "workspace as well as embedding files into external web pages and apps."]
     [:p {:style {:margin "4px 0 8px" :opacity 0.7 :font-size "13px"}}
      "Even when public link access for a file is enabled, the file will not be accessible by people outside the "
      "workspace unless they have the file link."]
     [:select {:value (or (<sub ::state/link-access) "allowed") :aria-label "Public link access"
               :style {:font "inherit" :padding "4px"}
               :on-change #(flow/dispatch ::state/set-link-access (.. % -target -value))}
      [:option {:value "allowed"} "Allow editors to enable for individual files"]
      [:option {:value "disabled"} "Disabled for all files"]]]))
