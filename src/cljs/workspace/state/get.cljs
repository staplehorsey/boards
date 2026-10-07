(ns workspace.state.get
  (:require [account.state.user]
            [uni.flow :as flow]))

(defn active-workspace-id [db] (:active-workspace-id db))
(flow/reg-sub ::active-workspace-id active-workspace-id)

(flow/reg-sub ::workspaces (fn [user] (sort-by #(some-> (:added %) .getTime) (:workspaces user))) [:account.state.user/user])
(flow/reg-sub ::workspace (fn [workspaces workspace-id] (first (filter #(= workspace-id (:workspace-id %)) workspaces))) [::workspaces])
(flow/reg-sub ::active-workspace identity [::workspace [::active-workspace-id]])
(flow/reg-sub ::active-workspace-key :workspace-key [::active-workspace])
;; Original: uPb.
(flow/reg-sub ::authed-editor-workspaces (fn [workspaces] (filter :editor workspaces)) [::workspaces])
;; Original: vPb.
(flow/reg-sub ::default-copy-move-workspace
              (fn [{:keys [active-workspace-id workspaces]}]
                (or (some #(when (= active-workspace-id (:workspace-id %)) %) workspaces) (first workspaces)))
              {:active-workspace-id [::active-workspace-id] :workspaces [::workspaces]})

(defn editor? [workspace] (:editor workspace))
(defn guest? [workspace] (:guest workspace))
(defn viewer? [workspace] (and workspace (not (editor? workspace)) (not (guest? workspace))))
(defn feature? [workspace feature] (boolean (get (:plan-features workspace) feature)))

(flow/reg-sub ::editor? editor? [::active-workspace])
(flow/reg-sub ::viewer? viewer? [::active-workspace])
(flow/reg-sub ::guest? guest? [::active-workspace])
(flow/reg-sub ::admin? :admin [::active-workspace])
(flow/reg-sub ::feature? feature? [::active-workspace])
(flow/reg-sub ::can-request-editor-access? (fn [ws] (and (viewer? ws) (feature? ws :non-admins))) [::active-workspace])
(flow/reg-sub ::workspace-locked? (fn [ws] (get-in ws [:data :locked])) [::active-workspace])
;; The active workspace's data (its policy switches) at `path`. Original: workspace-data.
(flow/reg-sub ::workspace-data (fn [ws path] (get-in ws (into [:data] path))) [::active-workspace])
;; File uploads are on unless an admin turned them off. Original: bOb.
(flow/reg-sub ::attachments-enabled? (fn [ws] (not= false (get-in ws [:data :attachments :enabled?]))) [::active-workspace])
;; Whether the user may invite people: admins, and editors when the workspace allows it.
(flow/reg-sub ::can-invite?
              (fn [ws] (boolean (or (:admin ws) (and (editor? ws) (not (guest? ws)) (not= "admin" (get-in ws [:data :allow-invites]))))))
              [::active-workspace])

;; ---------------------------------------------------------------------------
;; Plan limits

(defn set-limits
  "Records the plan limits ({:object {:used :limit}}) of workspace
  `workspace-id`, as the server last answered them."
  [db workspace-id limits]
  (update-in db [:user :workspaces]
             (fn [workspaces]
               (mapv #(cond-> % (= workspace-id (:workspace-id %)) (assoc :limits limits)) workspaces))))

(flow/reg-event ::set-limits set-limits)

(defn limit-reached?
  "Whether `limit` ({:used :limit}) is used up; no :limit is no limit.
  Original: rrb."
  [{:keys [used limit]}]
  (boolean (and limit (<= limit (or used 0)))))

(def ^:private free-pro-plans
  "Workspace plans that never have object limits. Original: APb."
  #{"pro-edu" "pro-free-6m" "pro-free-3m" "pro-startup" "edu-pro" "pro-free-1y" "pro-free"})

;; Original: WRb (free-pro-plan-member?).
(flow/reg-sub ::free-pro-plan-member?
              (fn [ws] (boolean (and (contains? free-pro-plans (:plan ws)) (not (guest? ws)))))
              [::active-workspace])

;; Original: user-object-limits (iKb), here the active workspace's, which is
;; where our server keeps the limits of a workspace without a paid plan.
(flow/reg-sub ::object-limits (fn [ws] (get-in ws [:limits :object])) [::active-workspace])

;; Whether the plan's object limit is used up. Original: VB.
(flow/reg-sub ::object-limit-reached?
              (fn [{:keys [limits free-pro-plan-member?]}] (and (limit-reached? limits) (not free-pro-plan-member?)))
              {:limits [::object-limits] :free-pro-plan-member? [::free-pro-plan-member?]})
