(ns settings.prefs.notifs.views
  "The Notifications settings (the settings dialog's Notifications tab, the
  original's preferences page section \"Notifications\", id
  notification-settings). Original: I7i (the section), F7i (the channels:
  Inbox, always on; Email, with a switch), and the table of types by
  channel, main.js:374100-374762 (the Activity and Administrative groups,
  one checkbox per enabled channel; v7i holds the channels' texts).

  Slack is left out: the port has no Slack integration (docs/feature-gaps.md),
  so its row and column never show."
  (:require [common.checkbox :refer [checkbox]]
            [app.api :as api]
            [notifications.preference :as preference]
            [page.switch :as switch]
            [settings.prefs.notifs.views.state :as state]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private fg "var(--us-fg-base-3a2db074)")
(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def ^:private border "var(--us-border-base-1a2a8605)")

(def channel-texts
  "The channels as the page lists them. Original: v7i."
  {:inbox {:label "Inbox" :description "Notifications are always sent to your Boards inbox." :toggle? false}
   :email {:label "Email" :description "Messages are sent to the email associated with the workspace."}})

(def ^:private listed-channels
  "Original: y7i (inbox, email, slack), without Slack."
  [:inbox :email])

(def ^:private type-channels
  "The channels a type has a checkbox for. Original: A7i (email, slack),
  without Slack."
  [:email])

(def groups
  "The types, by group. Original: the vector at main.js:374762."
  [{:title "Activity"
    :types [{:type ::preference/comment :label "Comments"}
            {:type ::preference/mention :label "Mentions"}
            {:type ::preference/reaction :label "Reactions"}
            {:type ::preference/assigned :label "Assignments"}
            {:type ::preference/daily-digest :label "Daily digest"
             :tip "Start off the day with a message that summarizes your latest unread notifications."}]}
   {:title "Administrative"
    :types [{:type ::preference/file-invite :label "File invitations"}
            {:type ::preference/file-access-request :label "File access requests"}
            {:type ::preference/role-request :label "Editor role requests"}
            {:type ::preference/new-domain-member :label "New member joined via workspace discovery"}]}])

(defn- channel-row
  "A channel: its name and description, and its switch. Original: F7i's rows."
  [channel on?]
  (let [{:keys [label description toggle?]} (channel-texts channel)]
    [:div {:data-channel (name channel)
           :style {:display :flex :align-items :center :gap "12px" :padding "12px 0"
                   :border-bottom (str "1px solid " border)}}
     [:div {:style {:flex 1 :display :flex :flex-direction :column}}
      [:span {:style {:font-weight 500 :color fg}} label]
      [:span {:style {:font-size "13px" :color fg-subtle}} description]]
     (when-not (false? toggle?)
       [:span {:aria-label (str label " notifications")}
        [switch/switch {:on? on? :on-click #(flow/dispatch ::state/toggle-notification-channel channel (not on?))}]])]))

(defn- type-row [{:keys [type label tip]} channels]
  [:tr {:data-type (name type)}
   [:td {:style {:padding "8px 0" :color fg}}
    label
    (when tip [:div {:style {:font-size "12px" :color fg-subtle}} tip])]
   ;; doall: the subscriptions are read while rendering, not later by a lazy seq.
   (doall
    (for [channel channels
          :let [on? (<sub ::state/enabled? channel type)]]
      ^{:key channel}
      [:td {:style {:text-align :center :width "80px"}}
       [checkbox {:checked? (boolean on?) :label (str label " by " (name channel))
                  :on-change #(flow/dispatch ::state/toggle-notification-type channel type %)}]]))])

(defn notification-settings
  "The section. Original: I7i with F7i."
  []
  (let [email? (<sub ::api/email?)
        enabled (cond-> (<sub ::state/enabled-notification-channels) (not email?) (assoc :email false))
        channels (filterv #(get enabled %) type-channels)]
    [:section {:id "notification-settings"}
     [:h3 {:style {:margin "0 0 4px" :font-size "16px" :font-weight 600}} "Notifications"]
     ;; A server without email: only the inbox, and no email settings or digest.
     (for [channel (if email? listed-channels [:inbox])]
       ^{:key channel} [channel-row channel (get enabled channel true)])
     (when-not email?
       [:p {:data-wc :email-off :style {:font-size "13px" :color fg-subtle :margin "12px 0 0"}}
        "This server doesn't send email, so notifications stay in your inbox."])
     (when (seq channels)
       [:table {:style {:width "100%" :border-collapse :collapse :margin-top "16px" :font-size "14px"}}
        (for [{:keys [title types]} groups]
          ^{:key title}
          [:tbody
           [:tr
            [:th {:style {:text-align :left :padding "16px 0 6px" :font-weight 600 :color fg}} title]
            (for [channel channels]
              ^{:key channel}
              [:th {:style {:font-weight 500 :font-size "13px" :color fg-subtle}} (:label (channel-texts channel))])]
           (for [t types] ^{:key (:type t)} [type-row t channels])])])]))
