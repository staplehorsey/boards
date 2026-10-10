(ns settings.workspace.views
  "The workspace's policy settings: Security (who may invite people, sharing
  outside the workspace) and Uploads (whether files may be uploaded, storage
  use and the largest files). Original: B$i and x$i (the admin and sharing
  controls) and P$i, Q$i, O$i, L$i and M$i (uploads), main.js:376265-376465."
  (:require [app.api :as api]
            [clojure.string :as str]
            [common.loader :as loader]
            [common.select :as select]
            [page.switch :as switch]
            [reagent.core :as r]
            [settings.layout :as l]
            [settings.uploads.state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]
            [workspace.state.guests]
            [navbar.views.workspace]
            [settings.workspace.avatar.state]
            [settings.workspace.key.state]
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

(defn- sso-session-timeout
  "How long a single sign-on session lasts before people sign in again.
  Original: the SAML settings' session timeout (s9i: hours, saved as
  saml.custom-timeout-secs)."
  [admin?]
  (r/with-let [hours (r/atom nil)]
    (let [secs (<sub :workspace.state.get/workspace-data [:saml :custom-timeout-secs])
          shown (or @hours (some-> secs (/ 3600) str) "")
          save! (fn []
                  (let [h (js/parseFloat @hours)]
                    (flow/dispatch :workspace.state.update/update-active-workspace
                                   {:data {:saml {:custom-timeout-secs (when-not (js/isNaN h) (* 3600 h))}}})
                    (reset! hours nil)))]
      [l/section
       [l/heading {} "Single sign-on sessions"]
       [l/card {}
        [:div {:data-wc "sso-session-timeout"
               :class (css :align-items :center :display :flex :justify-content :space-between :padding "16px" :gap "16px")}
         [:div {:class (css :display :flex :flex-direction :column :gap "4px" :flex-grow 1)}
          [:span {:class title-class} "Session timeout"]
          [:span {:class (cx body-class (css :color (v :fg-subtle)))}
           "Hours before people who signed in with single sign-on sign in again (1 to 720). Empty: 30 days."]]
         [:input {:type :number :min 1 :max 720 :value shown :disabled (not admin?) :aria-label "SSO session timeout in hours"
                  :style {:width "80px" :font "inherit" :padding "4px"}
                  :on-change #(reset! hours (.. % -target -value))
                  :on-key-down #(when (= "Enter" (.-key %)) (save!))}]
         (when admin? [l/action-button {:on-click save! :disabled? (nil? @hours)} "Save"])]]])))

(defn- user-offboarding
  "Where departing members' Private files go. Original: the Security
  settings' User offboarding (\"Automatically move departing users' files\")."
  [admin?]
  (let [{:keys [enabled? parent-id]} (<sub :workspace.state.get/workspace-data [:user-offboarding])
        folders (<sub :workspace.state.update/offboarding-folders)]
    [l/section
     [l/heading {} "User offboarding"]
     [l/card {:data-wc "user-offboarding"}
      [switch-row {:title "Automatically move departing users' files" :data-wc "offboarding-switch"
                   :description "Choose where departing users' \"Private\" files are moved. When someone leaves or is removed, their Private files move into a folder of their own there."
                   :on? (boolean enabled?)
                   :disabled? (not admin?)
                   :on-click #(flow/dispatch :workspace.state.update/set-offboarding {:enabled? (not enabled?)})}]
      (when enabled?
        [:<>
         [divider {}]
         [:div {:class (css :align-items :center :display :flex :justify-content :space-between :padding "16px" :gap "16px")}
          [:span {:class title-class} "Offboarding folder"]
          [select/select {:aria {:aria-label "Offboarding folder"} :disabled? (not admin?) :value (str parent-id)
                          :style {:max-width "300px"}
                          :options (into [{:value "" :label "Choose a folder…"}]
                                         (for [{:keys [item-id label]} folders] {:value (str item-id) :label label}))
                          :on-change #(when (seq %) (flow/dispatch :workspace.state.update/set-offboarding {:enabled? true :parent-id %}))}]]])]]))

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
     [user-offboarding admin?]
     [sso-session-timeout admin?]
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

;; ---------------------------------------------------------------------------
;; Guests

(defn- guest-row
  "A guest, what is shared with them, and the admin's actions."
  [{:keys [user-id email name shared-items] invited? :invited?}]
  (r/with-let [role (r/atom "member")]
    [:div {:data-wc "guest-row" :data-email email
           :class (css :display :flex :flex-direction :column :gap "8px" :padding "16px" :border-bottom-color (v :border-subtle)
                       :border-bottom-width "1px" :border-bottom-style :solid)}
     [:div {:class (css :display :flex :align-items :center :gap "8px")}
      [:div {:class (css :flex-grow 1 :min-width 0)}
       [:div {:class title-class} (if (str/blank? name) email name)]
       (when-not (str/blank? name) [:div {:class (cx body-class (css :color (v :fg-subtle)))} email])
       (when invited? [:div {:class (cx body-class (css :color (v :fg-subtle)))} "Hasn't signed up yet"])]
      (when-not invited?
        [:<>
         [select/select {:value @role :aria {:aria-label (str "Promote " email " as")} :on-change #(reset! role %)
                         :options (for [[v label] [["member" "Editor"] ["commenter" "Commenter"] ["viewer" "Viewer"] ["admin" "Admin"]]]
                                    {:value v :label label})}]
         [l/action-button {:on-click #(flow/dispatch :workspace.state.guests/promote-guest {:user-id user-id :role @role})}
          "Promote to workspace member"]])
      [l/action-button {:tint :red :on-click #(when (js/confirm (str "Stop sharing with " email "?"))
                                                (flow/dispatch :workspace.state.guests/remove-guest user-id))}
       "Remove"]]
     (into [:ul {:class (cx body-class (css :margin 0 :padding-left "20px" :color (v :fg-subtle)))}]
           (for [{:keys [item-id title role via]} shared-items]
             ^{:key (str item-id via)}
             [:li (str title " · " role (when (= "link" via) " (by link)"))]))]))

(defn guests-page
  "The workspace's guests. Original: the guests list of workspace.state.guests."
  []
  (r/with-let [_ (flow/dispatch :workspace.state.guests/load-shared-items)]
    (let [guests (<sub :workspace.state.guests/shared-items)
          admin? (<sub :workspace.state.get/admin?)]
      [:div {:data-wc "guests-settings" :class (css :max-width "600px")}
       [l/section
        [:div {:class (css :display :flex :align-items :center)}
         [l/heading {:class (css :flex-grow 1)} "Guests"]
         (when (seq guests)
           [l/action-button {:on-click #(flow/dispatch :workspace.state.guests/download-csv)} "Download as CSV"])]
        [:p {:class (cx body-class (css :color (v :fg-subtle) :margin-top 0))}
         "People outside the workspace with boards or folders shared with them."]
        (when-let [notice (<sub :workspace.state.guests/notice)]
          [:div {:role :status :class (css :margin-bottom "8px")} notice])
        [l/card {}
         (cond
           (not admin?) [:div {:class (css :padding "16px" :color (v :fg-subtle))} "Admins manage guests."]
           (<sub :workspace.state.guests/loading?) [:div {:class (css :padding "16px")} [loader/centered {}]]
           (empty? guests) [:div {:class (css :padding "16px" :color (v :fg-subtle))} "No guests."]
           :else (for [g guests] ^{:key (str (:user-id g))} [guest-row g]))]]])))

;; ---------------------------------------------------------------------------
;; Avatar and URL key

(defn- avatar-row
  "Original: the workspace avatar row (settings.workspace.avatar.state)."
  [workspace admin?]
  (r/with-let [file-input (atom nil)]
    [l/row {:class (css :align-items :center) :data-wc "workspace-avatar-setting"}
     [l/label {} "Avatar"]
     [l/value {:action (when admin? (if (:photo-url workspace) "Change" "Upload")) :action-wc :upload-workspace-avatar
               :on-action #(some-> @file-input .click)}
      [:div {:class (css :flex-grow 1)}
       [navbar.views.workspace/workspace-avatar workspace 32]
       [:input {:type "file" :accept ".jpg, .jpeg, .png, .gif, .webp" :aria-label "Workspace avatar"
                :ref #(when % (reset! file-input %)) :class (css :display :none)
                :on-change (fn [^js e]
                             (flow/dispatch :settings.workspace.avatar.state/update-avatar (aget (.. e -target -files) 0))
                             (set! (.. e -target -value) ""))}]]
      (when (and admin? (:photo-url workspace))
        [l/action-button {:tint :red :class (css :margin-right "12px")
                          :on-click #(flow/dispatch :settings.workspace.avatar.state/remove-avatar)}
         "Remove"])]]))

(defn- key-row
  "The workspace URL. Original: the settings.workspace.key form."
  [workspace admin?]
  (let [{:keys [editing? workspace-key state submitting? error]} (<sub :settings.workspace.key.state/form)
        base (str js/location.origin "/w/")]
    [l/row {:class (css :align-items :center) :data-wc "workspace-key-setting"}
     [l/label {} "URL"]
     (if editing?
       [l/form {:class (css :flex-grow 1) :on-submit #(flow/dispatch :settings.workspace.key.state/update-ws-key)}
        [:div {:class (css :display :flex :align-items :center :gap "4px")}
         [:span {:class (css :color (v :fg-subtle))} base]
         [l/input {:value workspace-key :aria-label "Workspace URL" :auto-focus true :size :s
                   :on-change #(flow/dispatch :settings.workspace.key.state/set-ws-key (str/lower-case %))}]]
        [:div {:data-wc "workspace-key-state" :class (css :margin-block "6px" :color (v :fg-subtle))}
         (case state
           :validating "Checking…"
           :available "Available"
           :current "This is the workspace's URL"
           :taken "That URL is taken"
           :invalid "Use 3 to 40 lowercase letters, numbers and dashes"
           :error "Couldn't check it"
           nil)]
        [l/form-error error]
        [l/buttons {:class (css :gap "8px")}
         [l/submit-button {:value "Save" :disabled? (or submitting? (not (#{:available} state)))}]
         [l/cancel-button {:on-click #(flow/dispatch :settings.workspace.key.state/hide-ws-key-form)}]]]
       [l/value {:action (when admin? "Change") :action-wc :change-workspace-key
                 :on-action #(flow/dispatch :settings.workspace.key.state/show-ws-key-form)}
        [l/text {:id "workspace-url"}
         (if-let [k (:workspace-key workspace)] (str base k) "Not set")]])]))

(defn identity-settings
  "The workspace's avatar and URL key (in General)."
  []
  (let [workspace (<sub :workspace.state.get/active-workspace)
        admin? (<sub :workspace.state.get/admin?)]
    [:div {:class (css :margin-bottom "20px")}
     [l/card {}
      [avatar-row workspace admin?]
      [key-row workspace admin?]]
     (when-let [error (<sub :settings.workspace.avatar.state/error)]
       [:div {:role :alert :class (css :color (v :fg-accent-danger) :margin-top "8px")} error])]))

;; ---------------------------------------------------------------------------
;; Usage

(defn- gb [bytes] (str (.toFixed (/ (or bytes 0) 1024 1024 1024) 2) " GB"))

(defn- dollars [cents] (str "$" (.toFixed (/ (or cents 0) 100) 2)))

(defn- usage-row [label value & [detail]]
  [:div {:class (css :align-items :center :display :flex :justify-content :space-between :padding "16px" :gap "16px")}
   [:div {:class (css :display :flex :flex-direction :column :gap "4px")}
    [:span {:class title-class} label]
    (when detail [:span {:class (cx body-class (css :color (v :fg-subtle)))} detail])]
   [:span {:class body-class} value]])

(defn- trend
  "Storage over the last 30 days, a bar a day."
  [days]
  (let [top (max 1 (apply max 1 (map :storage-bytes days)))]
    (into [:div {:data-wc "usage-trend" :aria-label "Storage over the last 30 days" :role :img
                 :class (css :display :flex :align-items :flex-end :gap "2px" :height "48px" :padding "16px")}]
          (for [{:keys [day storage-bytes]} days]
            ^{:key day}
            [:div {:title (str day ": " (gb storage-bytes))
                   :style {:flex 1 :min-width "3px" :height (str (max 2 (* 100 (/ storage-bytes top))) "%")
                           :background "var(--us-fg-accent-purple-4f1c4388)" :border-radius "2px"}}]))))

(defn usage-page
  "What the workspace used this month against its plan, and its bill (owners
  and admins). Our costs aren't shown here (they are the platform admin's)."
  []
  (r/with-let [state (r/atom {:loading? true})
               _ (-> (api/call! "workspace.get-usage" {:workspace-id (flow/sub @flow/app-db :workspace.state.get/active-workspace-id)})
                     (.then #(reset! state %))
                     (.catch #(reset! state {:error (or (some-> % :body :message) "Only owners and admins see the usage.")})))]
    (let [{:keys [loading? error storage editors seats free-members billed byo-turns egress-bytes editor-hours billing plan lapsed]
           credits :ai-credits days :trend} @state]
      [:div {:data-wc "usage-settings" :class (css :max-width "600px")}
       [l/section
        [l/heading {} "Usage this month"]
        (cond
          loading? [:p "Loading…"]
          error [:div {:role :alert :class (css :color (v :fg-accent-danger))} error]
          :else
          [l/card {}
           [usage-row "Storage" (str (gb (:used storage)) (when (:limit storage) (str " of " (gb (:limit storage)))))
            "Files, images and their thumbnails"]
           [divider {}]
           [usage-row "Data served" (gb egress-bytes) "Files downloaded, boards loaded and exports"]
           [divider {}]
           [usage-row "AI credits"
            (if (or (nil? credits) (:unlimited? credits))
              "No limit"
              (str (js/Math.floor (:used credits)) " used, " (js/Math.floor (:left credits)) " left"))
            (str (when (and credits (not (:unlimited? credits)))
                   (str (:allowance credits) " a month" (when (pos? (:bought-left credits)) (str ", " (js/Math.floor (:bought-left credits)) " bought")) ". "))
                 (if (pos? byo-turns) (str byo-turns " turns on your own key (not counted)") "Turns on your own key aren't counted"))]
           [divider {}]
           [usage-row "Editors" (if (and billing seats) (str editors " of " seats " seats") (str editors))
            (str free-members " viewers and commenters (free). " editor-hours " editor-hours this month.")]
           (when billing
             [:<>
              [divider {}]
              [usage-row "Your bill" (str (dollars (:month-cents billed)) " a month")
               (cond
                 lapsed "No plan: the workspace is read-only until one is chosen"
                 (= plan "trial") "Trial: no charge"
                 (= plan "custom") "Custom plan, invoiced separately"
                 :else "Billed yearly, shown per month")]])
           (when (seq days)
             [:<> [divider {}] [usage-row "Storage, last 30 days" ""] [trend days]])])]])))
