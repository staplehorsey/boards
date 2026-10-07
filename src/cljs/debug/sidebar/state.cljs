(ns debug.sidebar.state
  "The internal debug sidebar (board.debug.views.sidebar): a panel on the right of the page for
  staff and developers. It is there for people with the :debug feature, the platform admins and
  anyone whose local config (debug.config) says {:debug? true}; for everyone else it is off, as
  the command that opens it is. Original: debug.sidebar.state (debug? yil: the user's :debug
  feature; open? HCl and sidebar-open? r2d; toggle-sidebar oXk, close-sidebar JPm;
  current-sidebar-width Lmk, 400 while it is open; main.js:457545-457552)."
  (:require [account.state.user]
            [debug.config :as config]
            [uni.flow :as flow]))

(flow/reg-sub ::debug?
              (fn [{:keys [user feature?]}]
                (boolean (or feature? (:platform-admin user) (true? (config/config-get [:debug?])))))
              {:user [:account.state.user/user]
               :feature? [:account.state.user/feature? :debug]})

(flow/reg-sub ::open? (fn [db] (boolean (::sidebar-open? db))))

(flow/reg-sub ::current-sidebar-width
              (fn [{:keys [debug? open?]}] (if (and debug? open?) 400 0))
              {:debug? [::debug?] :open? [::open?]})

(defn toggle-sidebar
  "Original: oXk."
  [db]
  (update db ::sidebar-open? not))

(defn close-sidebar
  "Original: JPm."
  [db]
  (assoc db ::sidebar-open? false))

(flow/reg-event ::toggle-sidebar toggle-sidebar)
(flow/reg-event ::close-sidebar close-sidebar)

;; The tab the sidebar shows (kept apart from the board, as the original keeps it in local state).
(flow/reg-sub ::tab (fn [db _] (get db ::tab :selection)))
(flow/reg-event ::set-tab (fn [db tab] (assoc db ::tab tab)))
