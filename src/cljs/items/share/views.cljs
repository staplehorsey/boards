(ns items.share.views
  "The Share dialog of a board or folder and the list of what is shared with
  the user. Original: the share menu (Vfi) and the navbar's shared-with-me
  group.
  Server mode only: the local app has nobody to share with."
  (:require [account.state.user]
            [app.api]
            [app.root.state]
            [board.viewport.main.state]
            [board.viewport.state]
            [board.views.embed :as embed]
            [items.url]
            [command.registry :as registry]
            [app.root.views :as root-views]
            [clojure.string :as str]
            [common.button :as button]
            [common.icon :refer [icon]]
            [items.model :as model]
            [items.share.state :as state]
            [items.state]
            [items.state.access]
            [items.url.opts :as opts]
            [items.views.titlebar :as titlebar]
            [local.sync-views :as sync-views]
            [red.keyboard.views :as kb]
            [reagent.core :as r]
            [team.state.workspace-teams]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(defn- close! [] (flow/dispatch :app.root.state/close-modal))

(def ^:private roles [["viewer" "Can view"] ["commenter" "Can comment"] ["editor" "Can edit"]])

(defn- role-select [value on-change & [label]]
  (into [:select {:value value :aria-label (or label "Access") :style {:font "inherit" :padding "6px"}
                  :on-change #(on-change (.. % -target -value))}]
        (for [[v title] roles] [:option {:value v} title])))

(defn- section [title & children]
  (into [:div {:style {:display :flex :flex-direction :column :gap "6px"}}
         [:strong {:style {:font-size "13px"}} title]]
        children))

(defn- row [& children]
  (into [:div {:style {:display :flex :gap "8px" :align-items :center}}] children))

(defn- person-form [item-id]
  (r/with-let [email (r/atom "") role (r/atom "viewer")]
    (let [busy? (<sub ::state/busy?)
          add! #(when-not (str/blank? @email)
                  (flow/dispatch ::state/share-with-person item-id (str/trim @email) @role)
                  (reset! email ""))]
      [section "People"
       [row
        [:input {:type :email :placeholder "Email address" :aria-label "Email address" :value @email
                 :data-wc :share-email
                 :style {:flex 1 :padding "8px" :font "inherit"}
                 :on-change #(reset! email (.. % -target -value))
                 :on-key-down #(when (= "Enter" (.-key %)) (add!))}]
        [role-select @role #(reset! role %) "Person's access"]
        [button/styled-button {:variant :primary :size :s :disabled? busy? :data-wc :share-add-person :on-click add!}
         "Share"]]])))

(defn- team-form [item-id]
  (r/with-let [team (r/atom "") role (r/atom "viewer")]
    (let [teams (vals (<sub :team.state.workspace-teams/active-workspace-teams))]
      (when (seq teams)
        [section "Teams"
         [row
          [:select {:value @team :aria-label "Team" :data-wc :share-team
                    :style {:flex 1 :font "inherit" :padding "6px"}
                    :on-change #(reset! team (.. % -target -value))}
           [:option {:value ""} "Choose a team"]
           (for [t teams] ^{:key (:team-id t)} [:option {:value (str (:team-id t))} (:name t)])]
          [role-select @role #(reset! role %) "Team's access"]
          [button/styled-button {:variant :primary :size :s :data-wc :share-add-team
                                 :disabled? (str/blank? @team)
                                 :on-click #(flow/dispatch ::state/share-with-team item-id @team @role)}
           "Share"]]]))))

(defn- link-form [item-id]
  (r/with-let [role (r/atom "viewer") password (r/atom "")]
    (let [url (<sub ::state/new-link)]
      (if-not (<sub ::state/links-allowed?)
        [section "Link"
         [:div {:style {:opacity 0.7 :font-size "13px"} :data-wc :share-links-disabled}
          "Public link access is turned off for this workspace."]]
      [section "Link"
       [:div {:style {:opacity 0.7 :font-size "13px"}}
        "Anyone with the link can open this, without an account. People who aren't signed in only view, "
        "unless the link allows anonymous comments."]
       [row
        [role-select @role #(reset! role %) "Link access"]
        [:input {:type :password :placeholder "Password (optional)" :aria-label "Link password" :value @password
                 :data-wc :share-link-password :auto-complete "new-password"
                 :style {:flex 1 :padding "8px" :font "inherit" :min-width 0}
                 :on-change #(reset! password (.. % -target -value))}]
        [button/styled-button {:variant :secondary :size :s :data-wc :share-create-link
                               :disabled? (and (seq @password) (< (count @password) 8))
                               :on-click #(do (flow/dispatch ::state/create-link item-id @role @password)
                                              (reset! password ""))}
         "Create link"]]
       (when (and (seq @password) (< (count @password) 8))
         [:div {:style {:opacity 0.7 :font-size "13px"}} "A password has at least 8 characters."])
       (when url
         [row
          [:input {:type :text :read-only true :value url :aria-label "Share link" :data-wc :share-link
                   :style {:flex 1 :padding "8px" :font "inherit"}}]
          [button/styled-button {:variant :flat :size :s
                                 :on-click #(some-> js/navigator .-clipboard (.writeText url))}
           "Copy"]])]))))

(defn- option-switch [checked? disabled? label on-change data-wc]
  [:label {:style {:display :flex :gap "6px" :align-items :center :font-size "13px" :opacity (if disabled? 0.5 1)}}
   [:input {:type :checkbox :checked (boolean checked?) :disabled (boolean disabled?) :data-wc data-wc
            :on-change #(on-change (.. % -target -checked))}]
   label])

(defn- board-link
  "The board's own address to copy, with \"Include board position\" (the part of the board
  that shows now, after an @) and \"Open in presentation mode\": the second turns the first
  off, as in the original. Original: the share menu's THg and UHg with board-url-opts (UIg)."
  [item-id]
  (r/with-let [pos? (r/atom false) present? (r/atom false)]
    (let [item (<sub :items.state/item item-id)
          url (when item (<sub :items.url/labeled-url item))
          vk (<sub :board.viewport.main.state/selected-file-viewport-key)
          view (when (and vk (= item-id (:file-id vk))) (<sub :board.viewport.state/visible-canvas-rect vk))
          opts (opts/encode {:vw (when (and @pos? view) (select-keys view [:x :y :width :height]))
                             :presentation? @present?})
          link (str url (when opts (str "@" opts)))]
      (when url
        [section "Link to this board"
         (when view
           [option-switch @pos? @present? "Include board position"
            #(reset! pos? %) :share-include-position])
         [option-switch @present? @pos? "Open in presentation mode"
          #(do (reset! present? %) (when % (reset! pos? false))) :share-presentation]
         [row
          [:input {:type :text :read-only true :value link :aria-label "Board link" :data-wc :share-board-link
                   :style {:flex 1 :padding "8px" :font "inherit" :min-width 0} :on-focus #(.select (.-target %))}]
          [button/styled-button {:variant :flat :size :s :data-wc :share-copy-board-link
                                 :on-click #(some-> js/navigator .-clipboard (.writeText link))}
           "Copy"]]]))))

(defn- share-label [{:keys [kind email team-name]}]
  (case kind
    "user" email
    "team" (str "Team " team-name)
    "link" "Anyone with a link"
    kind))

(defn- link-password-buttons
  "Set a new password on a link share, or take its password off."
  [item-id {:keys [share-id password?]}]
  (r/with-let [editing? (r/atom false) password (r/atom "")]
    (let [save! #(when (>= (count @password) 8)
                   (flow/dispatch ::state/set-share-password item-id share-id @password)
                   (reset! password "")
                   (reset! editing? false))]
      (if @editing?
        [:<>
         [:input {:type :password :placeholder "New password" :aria-label "New link password" :value @password
                  :data-wc :share-new-password :auto-focus true :auto-complete "new-password"
                  :style {:width "130px" :padding "4px" :font "inherit"}
                  :on-change #(reset! password (.. % -target -value))
                  :on-key-down #(case (.-key %) "Enter" (save!) "Escape" (do (.stopPropagation %) (reset! editing? false)) nil)}]
         [button/styled-button {:variant :secondary :size :s :data-wc :share-save-password
                                :disabled? (< (count @password) 8) :on-click save!}
          "Save"]]
        [:<>
         [button/styled-button {:variant :flat :size :s :data-wc :share-set-password :on-click #(reset! editing? true)}
          (if password? "Change password" "Add password")]
         (when password?
           [button/styled-button {:variant :flat :size :s :data-wc :share-remove-password
                                  :on-click #(flow/dispatch ::state/set-share-password item-id share-id nil)}
            "Remove password"])]))))

(defn- link-extras
  "A link's address to copy again, and whether people who aren't signed in may
  do what the link allows (comment, or edit) or only view. Original: the
  share menu's \"Allow anonymous comments\" (and edits) switch (DTf,
  `:allow-visitor-updates`)."
  [item-id {:keys [share-id role url] :as s}]
  [:div {:style {:display :flex :flex-direction :column :gap "4px" :padding "0 0 6px"}}
   (when url
     [row
      [:input {:type :text :read-only true :value url :aria-label "Link address" :data-wc :share-link-url
               :style {:flex 1 :padding "4px" :font "inherit" :min-width 0} :on-focus #(.select (.-target %))}]
      [button/styled-button {:variant :flat :size :s :on-click #(some-> js/navigator .-clipboard (.writeText url))} "Copy"]])
   (when (not= "viewer" role)
     [:label {:style {:display :flex :gap "6px" :align-items :center :font-size "13px"}}
      [:input {:type :checkbox :checked (boolean (:allow-anonymous? s)) :data-wc :share-allow-anonymous
               :on-change #(flow/dispatch ::state/set-share-anonymous item-id share-id (.. % -target -checked))}]
      (str "Allow anonymous comments" (when (= "editor" role) " and edits"))])])

(defn- shares-list [item-id]
  (let [shares (<sub ::state/shares item-id)]
    (when (seq shares)
      [section "Shared with"
       (into [:ul {:style {:list-style :none :margin 0 :padding 0}}]
             (for [{:keys [share-id role] :as s} shares]
               ^{:key share-id}
               [:li {:data-wc :share-row
                     :style {:display :flex :gap "8px" :align-items :center :padding "6px 0"
                             :border-bottom "1px solid rgba(128,128,128,.25)"}}
                [:span {:style {:flex 1 :overflow :hidden :text-overflow :ellipsis}} (share-label s)
                 (when (:password? s) [:span {:data-wc :share-has-password :style {:opacity 0.7}} " (password protected)"])]
                [:span {:style {:opacity 0.7}} (case role "editor" "Can edit" "commenter" "Can comment" "Can view")]
                (when (= "link" (:kind s))
                  [link-password-buttons item-id s])
                [button/styled-button {:variant :flat :size :s :data-wc :share-remove
                                       :on-click #(flow/dispatch ::state/unshare item-id share-id)}
                 "Remove"]]))
       (doall
        (for [s shares :when (= "link" (:kind s))]
          ^{:key (str "link-" (:share-id s))} [link-extras item-id s]))])))

(defn- access-requests [item-id]
  (let [requests (<sub ::state/access-requests item-id)]
    (when (seq requests)
      [section "Requests for access"
       (into [:ul {:style {:list-style :none :margin 0 :padding 0} :data-wc :access-requests}]
             (for [{:keys [request-id name email message]} requests]
               ^{:key request-id}
               [:li {:style {:display :flex :gap "8px" :align-items :center :padding "6px 0"
                             :border-bottom "1px solid rgba(128,128,128,.25)"}}
                [:span {:style {:flex 1 :overflow :hidden :text-overflow :ellipsis}}
                 (or (not-empty name) email) (when (seq message) [:span {:style {:opacity 0.7}} (str ": " message)])]
                [button/styled-button {:variant :secondary :size :s :aria {:label (str "Allow " email " to view")}
                                       :on-click #(flow/dispatch ::state/resolve-access-request item-id request-id true "viewer")}
                 "Can view"]
                [button/styled-button {:variant :secondary :size :s :aria {:label (str "Allow " email " to edit")}
                                       :on-click #(flow/dispatch ::state/resolve-access-request item-id request-id true "editor")}
                 "Can edit"]
                [button/styled-button {:variant :flat :size :s :aria {:label (str "Deny " email)}
                                       :on-click #(flow/dispatch ::state/resolve-access-request item-id request-id false nil)}
                 "Deny"]]))])))

(defn- tab-button [tab id label]
  [:button {:type :button :role :tab :aria-selected (= id @tab) :on-click #(reset! tab id)
            :style {:border :none :background :none :font "inherit" :cursor :pointer :padding "4px 0"
                    :font-weight (if (= id @tab) 600 400) :opacity (if (= id @tab) 1 0.6)
                    :border-bottom (if (= id @tab) "2px solid currentColor" "2px solid transparent")}}
   label])

(defn- share-dialog [{:keys [item-id initial-tab]}]
  (r/with-let [tab (r/atom (or initial-tab :share))]
  (let [item (<sub :items.state/item item-id)
        error (<sub ::state/error)
        embed? (and item (embed/embeddable? item))]
    [:div {:role :dialog :aria-modal true :data-wc :share-dialog
           :style {:position :absolute :top 0 :left 0 :width "100%" :height "100%" :display :flex
                   :justify-content :center :align-items :flex-start :padding "12vh 16px"
                   :background "rgba(0,0,0,.4)" :box-sizing :border-box}
           :on-mouse-down #(when (= (.-target %) (.-currentTarget %)) (close!))}
     [kb/bindings {"esc" (fn [] (close!) true)} :modal? true]
     [:div {:style {:background "Canvas" :color "CanvasText" :border-radius "8px" :width "520px" :max-width "100%"
                    :max-height "100%" :overflow :auto :display :flex :flex-direction :column :padding "16px"
                    :gap "16px" :box-shadow "0 6px 24px rgba(0,0,0,.3)"}
            :on-mouse-down #(.stopPropagation %)}
      [:strong (str "Share " (if item (model/item-label item) "this"))]
      ;; The original's share menu has tabs; the port's Export is a dialog of its own.
      (when embed?
        [:div {:role :tablist :style {:display :flex :gap "16px"}}
         [tab-button tab :share "Share"]
         [tab-button tab :embed "Embed"]])
      (if (and embed? (= :embed @tab))
        [embed/embed-tab item-id]
        [:<>
         [person-form item-id]
         [team-form item-id]
         [link-form item-id]
         (when embed? [board-link item-id])])
      (when error [:div {:role :alert :data-wc :share-error :style {:color "crimson"}} error])
      (when-not (and embed? (= :embed @tab))
        [:<>
         [access-requests item-id]
         [shares-list item-id]])]])))

(defmethod root-views/modal-view* state/modal-id [_ args] [share-dialog args])

;; ---------------------------------------------------------------------------
;; The titlebar's Share button

(defn- share-loader
  "Reads what the Share button's tooltip says (the item's shares, the requests
  waiting, the workspace's link access) when an item opens."
  [item-id]
  (r/with-let [_ (do (flow/dispatch ::state/load-shares item-id)
                     (flow/dispatch ::state/load-access-requests item-id)
                     (flow/dispatch ::state/load-link-access))]
    nil))

(defn share-button
  "Opens the Share dialog of `item`, for those who can change the item. In
  server mode; in the local editions (outside parity runs) it says sharing
  needs a server and offers one (local.sync-views). Original: ogi / the
  share menu button."
  [{:keys [item]}]
  (let [server? (app.api/server-mode?)
        requests (when server? (seq (<sub ::state/access-requests (:item-id item))))]
    ;; An anonymous visitor shares nothing (they may edit a board a link lets them edit).
    (when (and (or server? (sync-views/enabled?)) (<sub :items.state.access/can-write-content? (:item-id item))
               (not (:visitor? (<sub :account.state.user/user))))
      [:<>
       (when server? ^{:key (str (:item-id item))} [share-loader (:item-id item)])
       ;; Original: lgi, the Embed… command beside the share menu (boards only, with a server).
       (when (and server? (embed/embeddable? item))
         [registry/command {:id :embed-item :title "Embed…" :icon :embed-outline-20 :category :file
                            :on-invoke-fn #(flow/dispatch ::state/show-share-menu (:item-id item) {:initial-tab :embed})}])
       ;; The tooltip says who can open it (hgi); a dot means requests for access are waiting (igi).
       [titlebar/group-button {:tooltip (if server? (<sub ::state/permission-summary (:item-id item)) "Share")
                               :tooltip-delay 0 :selected? false :data-wc "share-button"
                               :on-click #(if server?
                                            (flow/dispatch ::state/show-share-menu (:item-id item))
                                            (sync-views/prompt! :share (:item-id item)))}
        [icon {:icon :person-add-outline-20}]
        "Share"
        (when requests
          [:span {:data-wc :share-requests-dot :aria-label "Requests for access"
                  :style {:width "6px" :height "6px" :border-radius "50%" :background "oklch(61% 0.148288 249)"
                          :margin-left "4px"}}])]])))
