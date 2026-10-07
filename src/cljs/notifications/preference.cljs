(ns notifications.preference
  "Which notifications a person gets on which channel, from their user data.
  Original: notifications.preference (Btc, main.js:208392; the types are its
  keywords :notifications.preference/comment, mention, reaction, assigned,
  daily-digest, file-invite, file-access-request, role-request and
  new-domain-member). The server reads the same settings to decide what to
  email (server/src/notify_mail.rs, `allows`).

  Settings live at [:notifications :channels channel] (a channel on or off,
  on by default) and [:notifications :settings channel type]. Every type is
  on by default except assignments by email and reactions; the older
  [:email-marketing …] settings count while a type was never set.")

(def channels
  "The channels a type can be turned on or off for. Original: the channel check
  of Btc (#{:email :slack})."
  #{:email :slack})

(def types
  "Original: ptc."
  #{::reaction ::daily-digest ::new-domain-member ::role-request ::comment ::file-invite
    ::assigned ::file-access-request ::mention})

(def ^:private off-by-default-for-email
  "Original: utc."
  #{::assigned})

(defn channel-enabled?
  "Whether `channel` is on in the user data. Original: mtc."
  [channel user-data]
  (get-in user-data [:notifications :channels channel] true))

(defn enabled?
  "Whether `type` notifications are sent on `channel` to the person with
  `user-data`. Original: Btc."
  [channel type user-data]
  (when (nil? channel) (throw (ex-info "No notification channel provided" {:channel channel :notification-type type})))
  (when-not (contains? channels channel)
    (throw (ex-info (str "Unknown notification channel: " (pr-str channel)) {:channel channel :notification-type type})))
  (when (nil? type) (throw (ex-info "No notification preference type provided" {:channel channel :notification-type type})))
  (when-not (contains? types type)
    (throw (ex-info (str "Unknown notification type: " (pr-str type)) {:channel channel :notification-type type})))
  (when (nil? user-data) (throw (ex-info "No user data provided" {:channel channel :notification-type type})))
  (let [frequency (get-in user-data [:email-marketing :frequency])
        domain-join (get-in user-data [:email-marketing :notify-domain-join])
        digest (get-in user-data [:email-marketing :daily-digest])
        on? (channel-enabled? channel user-data)
        setting (get-in user-data [:notifications :settings channel type])
        value (if (nil? setting)
                (not (and (= :email channel) (contains? off-by-default-for-email type)))
                setting)]
    (cond
      (= type ::new-domain-member)
      (if (or (boolean? setting) (nil? domain-join)) (and on? value) (and on? domain-join))

      (= type ::comment)
      (if (or (boolean? setting) (nil? frequency)) (and on? value) (and (= frequency :all) on?))

      (= type ::mention)
      (if (or (boolean? setting) (nil? frequency))
        (and on? value)
        (and (or (= frequency :all) (= frequency :urgent)) on?))

      (and (= type ::reaction) (= :email channel))
      (if (boolean? setting) (and on? value) false)

      (and (= type ::daily-digest) (= :email channel))
      (cond (boolean? setting) (and on? value)
            (boolean? digest) (and on? digest)
            :else (and on? true))

      (= type ::daily-digest)
      (if (boolean? setting) (and on? value) false)

      :else (and on? value))))
