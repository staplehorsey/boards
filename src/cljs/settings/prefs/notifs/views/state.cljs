(ns settings.prefs.notifs.views.state
  "The notification settings: a channel on or off, a type on or off for a
  channel, and which channels are on. Original:
  settings.prefs.notifs.views.state (main.js:373963, registered at 517143:
  toggle-notification-channel r7i, enabled-notification-channels t7i,
  toggle-notification-type x8)."
  (:require [account.state.user :as user]
            [notifications.preference :as preference]
            [uni.flow :as flow]))

(defn toggle-notification-channel
  "Turns `channel` (:email) on or off. Original: r7i."
  [db channel on?]
  (user/update-user-data db [:notifications :channels channel] on?))

(defn toggle-notification-type
  "Turns notifications of `type` on or off for `channel`. Original: x8."
  [db channel type on?]
  (user/update-user-data db [:notifications :settings channel type] on?))

(defn enabled-notification-channels
  "{:email on? :slack on?}: Slack counts only once it's installed (never, in
  this port: Slack isn't part of it). Original: t7i."
  [user-data slack-installed?]
  {:email (preference/channel-enabled? :email user-data)
   :slack (if slack-installed? (preference/channel-enabled? :slack user-data) false)})

(flow/reg-event ::toggle-notification-channel toggle-notification-channel)
(flow/reg-event ::toggle-notification-type toggle-notification-type)
(flow/reg-sub ::enabled-notification-channels
              (fn [user-data _] (enabled-notification-channels (or user-data {}) false))
              [:account.state.user/user-data])
(flow/reg-sub ::enabled?
              (fn [user-data channel type] (preference/enabled? channel type (or user-data {})))
              [:account.state.user/user-data])
