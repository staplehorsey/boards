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
