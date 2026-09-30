(ns color-mode.state
  "Light/dark mode: the user's setting (:whimsy light, :light pure light,
  :dark, or :system) and the OS preference."
  (:require [account.state.user :as user]
            [goog.net.Cookies]
            [uni.flow :as flow]
            [workspace.state.get :as get]))

(def ^:private setting-path [:settings :color-mode])
(def ^:private modes [:whimsy :light :dark :system])
(def ^:private mode? (set modes))
(def ^:private cookie-modes (into {} (map (juxt name identity)) modes))

(def color-mode-options
  [{:label "Light" :value :whimsy}
   {:label "Pure Light" :value :light}
   {:label "Dark" :value :dark}
   {:label "System" :value :system}])

(flow/reg-sub ::root ::root)

(flow/reg-sub ::user-color-mode
              (fn [data] (let [m (get-in data setting-path)] (when (mode? m) m)))
              [::user/user-data []])

(flow/reg-sub ::color-mode
              (fn [{:keys [root user-color-mode]}] (or user-color-mode (:mode root) :system))
              {:root [::root] :user-color-mode [::user-color-mode]})

(defn set-color-mode [db mode]
  (if (mode? mode) (user/update-user-data db setting-path mode) db))

(flow/reg-event ::set-color-mode set-color-mode)

(defn update-system-dark-mode [db dark?]
  (assoc-in db [::root :system-dark?] (boolean dark?)))

(flow/reg-event ::update-system-dark-mode update-system-dark-mode)

(defn- media-matches? [query]
  (some-> (when (.-matchMedia js/window) (js/window.matchMedia query)) .-matches))

(defonce ^:private system-listener (atom nil))

(defn- watch-system-dark-mode! []
  (when-not @system-listener
    (let [listener (fn [e] (flow/dispatch ::update-system-dark-mode (boolean (.-matches e))))]
      (when-let [mq (when (.-matchMedia js/window) (js/window.matchMedia "(prefers-color-scheme: dark)"))]
        (if (.-addEventListener mq) (.addEventListener mq "change" listener) (.addListener mq listener))
        (reset! system-listener listener)))))

(defn init-root
  "Starts following the OS preference; seeds the mode from the \"whicm\" cookie."
  [db]
  (watch-system-dark-mode!)
  (update db ::root
          (fn [root]
            (or root
                (let [cookie (.get (goog.net.Cookies/getInstance) "whicm")]
                  {:mode (or (when (string? cookie) (get cookie-modes (.toLowerCase (.trim cookie)))) :system)
                   :system-dark? (boolean (media-matches? "(prefers-color-scheme: dark)"))})))))

(flow/reg-event ::init-root init-root)

(flow/reg-sub ::pure-light-mode-feature? identity [::get/feature? :pure-light-mode])

(flow/reg-sub ::color-mode-options
              (fn [pure-light?] (if pure-light? color-mode-options (filterv #(not= :light (:value %)) color-mode-options)))
              [::pure-light-mode-feature?])

(defn cycle-color-mode [db]
  (let [current (flow/sub db ::color-mode)
        values (remove #{:system} (map :value (flow/sub db ::color-mode-options)))
        next-mode (get (zipmap values (rest (cycle values))) current (first values))]
    (set-color-mode db next-mode)))

(flow/reg-event ::cycle-color-mode cycle-color-mode)

(flow/reg-sub ::system-dark-mode? (fn [root] (boolean (:system-dark? root))) [::root])

(defn effective-color-mode
  "The mode in effect: :system resolves to :dark or :whimsy."
  [{:keys [color-mode system-dark?]}]
  (let [mode (if (mode? color-mode) color-mode :system)]
    (if (= :system mode) (if system-dark? :dark :whimsy) mode)))

(flow/reg-sub ::effective-color-mode effective-color-mode
              {:color-mode [::color-mode] :system-dark? [::system-dark-mode?]})

(flow/reg-sub ::effective-color-mode? (fn [mode m] (= mode m)) [::effective-color-mode])
(flow/reg-sub ::dark-mode? (fn [mode] (= :dark mode)) [::effective-color-mode])
