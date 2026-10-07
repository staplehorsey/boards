(ns settings.workspace.views
  "The workspace's policy settings: Security (who may invite people, sharing
  outside the workspace) and Uploads (whether files may be uploaded, storage
  use and the largest files). Original: B$i and x$i (the admin and sharing
  controls) and P$i, Q$i, O$i, L$i and M$i (uploads), main.js:376265-376465."
  (:require [clojure.string :as str]
            [common.loader :as loader]
            [page.switch :as switch]
            [reagent.core :as r]
            [settings.layout :as l]
            [settings.uploads.state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]
            [workspace.state.update]))

(def ^:private title-class
  (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
      (css :color (v :fg-base))))

(def ^:private body-class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4 "us-f3b60761"))

(defn- switch-row
  "A row with a title, a description and a switch. Original: B$i's row, P$i."
  [{:keys [title description on? disabled? on-click data-wc]}]
  [:div {:data-wc data-wc
         :class (css :align-items :center :display :flex :justify-content :space-between :padding "16px" :gap "16px")}
   [:div {:class (css :display :flex :flex-direction :column :gap "4px" :flex-grow 1)}
    [:span {:class title-class} title]
    (when description [:span {:class (cx body-class (css :color (v :fg-subtle)))} description])]
   [:span {:aria-label title :class (when disabled? (css :pointer-events :none :opacity ".5"))}
    [switch/switch {:on? on? :on-click (when-not disabled? on-click)}]]])

(defn- divider
  "Original: M$i."
  [{:keys [class]}]
  [:div {:class (cx (css :height "1px" :background-color (v :border-base)) class)}])

(defn security-page
  "Original: B$i (only admins invite) with x$i's public link access."
  []
  (let [admin? (<sub :workspace.state.get/admin?)]
    [:div {:data-wc "security-settings" :class (css :max-width "600px")}
     [l/section
      [l/heading {} "Admin and sharing controls"]
      [l/card {}
       [switch-row {:title "Only admins can invite new members" :data-wc "admin-only-invites"
                    :description "Restrict invitations so only admins can add new members."
                    :on? (= "admin" (<sub :workspace.state.get/workspace-data [:allow-invites]))
                    :disabled? (not admin?)
                    :on-click #(flow/dispatch :workspace.state.update/toggle-admin-only-invites)}]
       [divider {}]
       [switch-row {:title "Prevent files from being shared outside of the workspace" :data-wc "prevent-external-sharing"
                    :description "No share links, and boards are shared only with members. Shares made before stop working for people outside."
                    :on? (boolean (<sub :workspace.state.get/workspace-data [:prevent-external-sharing?]))
                    :disabled? (not admin?)
                    :on-click #(flow/dispatch :workspace.state.update/toggle-external-sharing)}]]]
     (when-let [{:keys [message]} (<sub :workspace.state.update/error)]
       [:div {:role :alert :class (css :color (v :fg-accent-danger))} message])]))

;; ---------------------------------------------------------------------------
;; Uploads

(defn file-size
  "Bytes in KB, MB or GB. Original: $W.yZb."
  [n]
  (let [n (or n 0)
        [v unit] (cond (>= n (* 1024 1024 1024)) [(/ n 1024 1024 1024) "GB"]
                       (>= n (* 1024 1024)) [(/ n 1024 1024) "MB"]
                       (>= n 1024) [(/ n 1024) "KB"]
                       :else [n "bytes"])]
    (str (if (or (= unit "bytes") (>= v 10)) (js/Math.round v) (.toFixed v 1)) " " unit)))

(defn- progress-circle
  "Original: L$i."
  [{:keys [progress size] :or {size 20}}]
  (let [angle (* 2 js/Math.PI (min 1 (max 0 progress)))
        x (+ 10 (* 8 (js/Math.sin angle)))
        y (- 10 (* 8 (js/Math.cos angle)))]
    [:svg {:width size :height size :view-box "0 0 20 20" :fill "none" :class (css :display :block :flex-shrink 0)}
     [:circle {:cx 10 :cy 10 :r 9 :stroke-width 2 :class (css :stroke (v :border-base))}]
     (when (pos? progress)
       (if (>= progress 1)
         [:circle {:cx 10 :cy 10 :r 8 :class (css :fill (v :fg-accent-green))}]
         [:path {:d (str "M10 10 L10 2 A8 8 0 " (if (> progress 0.5) 1 0) " 1 " x " " y " Z")
                 :class (css :fill (v :fg-accent-green))}]))]))

(defn- file-row
  "Original: O$i."
  [{:keys [attachment-id title item-type file-details]}]
  (let [{:keys [file-name file-size]} file-details]
    [:<>
     [divider {}]
     [:div {:data-wc "upload-row" :data-attachment-id (str attachment-id)
            :class (css :align-items :center :display :flex :gap "12px" :margin-block "15px" :margin-inline "20px")}
      [:div {:class (css :flex-shrink 1 :min-width 0)}
       [:div {:class (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap :color (v :fg-base))}
        (if (= "comment" item-type) (str "Comment on '" title "'") title)]
       [:div {:class (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap :color (v :fg-subtle))} file-name]]
      [:span {:class (css :white-space :nowrap :margin-left :auto)} (settings.workspace.views/file-size file-size)]]]))

(defn- usage
  "Original: Q$i."
  []
  (let [{:keys [used limit]} (<sub :settings.uploads.state/usage)
        files (<sub :settings.uploads.state/attachments)]
    [:<>
     [:div {:class (css :align-items :center :display :flex :height "32px" :gap "8px" :margin-block "15px" :margin-inline "20px")}
      [progress-circle {:progress (if (and limit (pos? limit)) (/ used limit) 0) :size 16}]
      [:span {:data-wc "storage-used"}
       (if limit
         (str (js/Math.round (* 100 (/ used limit))) "% of " (file-size limit) " used")
         (str (file-size used) " used"))]
      [:span {:class (css :margin-left :auto :color (v :fg-base))} "Largest files"]]
     (cond
       (<sub :settings.uploads.state/fetching?)
       [:div {:class (css :display :flex :justify-content :center :padding-block "20px")} [loader/centered {}]]

       (empty? files)
       [:<> [divider {}] [:div {:class (css :margin-block "15px" :margin-inline "20px" :color (v :fg-subtle))} "No files uploaded yet."]]

       :else
       (for [f files] ^{:key (str (:attachment-id f))} [file-row f]))]))

(defn uploads-page
  "Original: P$i with Q$i."
  []
  (r/with-let [_ (flow/dispatch :settings.uploads.state/request-attachment-details)]
    (let [admin? (<sub :workspace.state.get/admin?)]
      [:div {:data-wc "uploads-settings" :class (css :max-width "600px")}
       [l/section
        [l/heading {} "Uploads"]
        [l/card {}
         [switch-row {:title "Allow file uploads" :data-wc "allow-uploads"
                      :description "When enabled, editors can upload approved file formats."
                      :on? (<sub :workspace.state.get/attachments-enabled?) :disabled? (not admin?)
                      :on-click #(flow/dispatch :workspace.state.update/toggle-attachments)}]
         [divider {}]
         (if admin?
           [usage]
           [:div {:class (css :margin-block "15px" :margin-inline "20px" :color (v :fg-subtle))} "Admins see the workspace's storage use here."])]]
       (when-let [{:keys [message]} (<sub :workspace.state.update/error)]
         [:div {:role :alert :class (css :color (v :fg-accent-danger))} (str/trim message)])])))
