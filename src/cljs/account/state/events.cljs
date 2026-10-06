(ns account.state.events
  "Account events. Original: gHe (main.js:249499), which when logged in
  watches the account's events from the server (watch-account-events).
  Here the server's live socket (items.realtime.state) carries them, in
  server mode: `user` (the user's profile or settings changed, in another
  browser), `workspaces` (the user joined, left or changed role in a
  workspace, or one was renamed or changed plan), `members` (a workspace's
  members or roles changed) and `workspace` (its name, plan or status
  changed; docs/SERVER.md). The account is read again, and the page follows:
  the settings, the plan and its limits, the user's role in the open
  workspace (which decides whether its boards can be edited), and the
  members. The local app has no server and nothing to hear."
  (:require [account.state.user :as user]
            [app.api :as api]
            [common.reactions.state]
            [app.server :as server]
            [items.realtime.state :as realtime]
            [notifications.state]
            [team.state.workspace-teams]
            [items.state.pinlist]
            [uni.flow :as flow]
            [workspace.settings.state :as settings]
            [workspace.state.members :as members]))

(flow/reg-event ::init (fn [db] db))

(defn- fetch-user! []
  (-> (api/call! "account.get-user" {})
      (.then #(flow/dispatch ::user-loaded %))
      (.catch (fn [e] (js/console.warn "Reading the account failed" (clj->js e))))))

(defn- keep-local-parts
  "`workspace` as the server lists it, with what this page worked out for it
  when it opened it (the ids of its My boards and trash)."
  [old-workspaces workspace]
  (let [old (some #(when (= (:workspace-id workspace) (:workspace-id %)) %) old-workspaces)]
    (merge workspace (select-keys old [:private-section-id :trash-id]))))

(defn user-loaded
  "The account as the server has it now (an `account.get-user` answer). The
  settings are taken unless this page has changes of its own on their way;
  an open workspace that is gone, suspended or the user left is closed."
  [db body]
  (let [fresh (server/client-user body)
        old (:user db)
        active-id (:active-workspace-id db)
        ;; A guest workspace (a shared item's) is not the account's: this page keeps it.
        workspaces (into (mapv #(keep-local-parts (:workspaces old) %) (:workspaces fresh))
                         (filter :guest (:workspaces old)))
        active-old (some #(when (= active-id (:workspace-id %)) %) (:workspaces old))
        active (some #(when (= active-id (:workspace-id %)) %) workspaces)
        db (assoc db :user (assoc fresh
                                  :workspaces workspaces
                                  :data (if (zero? @user/pending-writes) (:data fresh) (:data old))))]
    (cond
      ;; Gone (the user was removed, or it was deleted) or suspended: open another.
      (or (nil? active) (:suspended active))
      (do (let [other (some #(when-not (:suspended %) %) workspaces)]
            (if other
              (server/switch-workspace! (:workspace-id other))
              (js/location.reload)))
          db)

      ;; A new role: what the user can edit in the open workspace changes.
      (not= (:role active-old) (:role active))
      (realtime/set-access db (server/workspace-access active))

      :else db)))

(flow/reg-event ::user-loaded user-loaded)

(defn handle-event
  "An account event (`event` a string) from the server. Original: the
  handler watch-account-events installs."
  [db event workspace-id]
  ;; New notifications only ask for the inbox.
  (if (= "notifications" event)
    (when (= workspace-id (:active-workspace-id db)) (flow/dispatch :notifications.state/fetch))
    (fetch-user!))
  (when (and (= "members" event) (= workspace-id (:active-workspace-id db)))
    (flow/dispatch ::members-changed workspace-id))
  ;; A viewer asked for editor access: the admins' open Members tab shows it.
  (when (and (= "role-requests" event) (= workspace-id (:active-workspace-id db)) (flow/sub db ::settings/open?))
    (settings/load-role-requests!))
  ;; The user's favorites changed in another browser.
  (when (and (= "favorites" event) (= workspace-id (:active-workspace-id db)))
    (flow/dispatch :items.state.pinlist/load-favorites))
  ;; A team was made, changed or deleted: the tree's team sections follow.
  (when (and (= "teams" event) (= workspace-id (:active-workspace-id db)))
    (flow/dispatch :team.state.workspace-teams/reload))
  ;; The user joined or left a private team (or one became private or open): what they may see
  ;; in the workspace changed, so the page reads it all again.
  (when (and (= "team-access" event) (= workspace-id (:active-workspace-id db)))
    (js/setTimeout #(js/location.reload) 300))
  ;; The workspace's custom emojis changed.
  (when (and (= "emojis" event) (= workspace-id (:active-workspace-id db)))
    (flow/dispatch :common.reactions.state/fetch-custom-emojis true))
  db)

(flow/reg-event ::account-event handle-event)

(flow/reg-event ::members-changed
                (fn [db workspace-id]
                  (when (flow/sub db ::settings/open?) (settings/load-members!))
                  (members/load-members db workspace-id)))
