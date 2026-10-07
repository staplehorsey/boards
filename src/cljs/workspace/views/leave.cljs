(ns workspace.views.leave
  "\"Leave <workspace>?\": what leaving means for the boards, then leaving
  and opening another workspace (account.state.invitations)."
  (:require [account.state.invitations]
            [app.root.views :as root-views]
            [common.button :refer [styled-button centered]]
            [settings.layout :as l]
            [uni.core :refer [css]]
            [uni.flow :as flow :refer [<sub]]))

(defn- leave-modal []
  (let [{:keys [workspace busy? error]} (<sub :account.state.invitations/leave)
        close #(flow/dispatch :account.state.invitations/cancel-leave)]
    [l/prompt {:labelledby "leave-workspace-header" :on-close close :class (css :max-width "450px") :data-wc "leave-workspace-dialog"}
     [:div {:class (css :padding "40px" :display :flex :flex-direction :column :gap "16px")}
      [l/dialog-header {:header-id "leave-workspace-header" :title (str "Leave " (:name workspace) "?")}]
      [:p {:class (css :margin 0 :color (v :fg-subtle))}
       "You won't see its boards any more, unless someone invites you again. "
       "What's in your Private section stays in the workspace, hidden from everyone; an admin may move it to a folder they choose."]
      [l/form-error error]
      [:div {:class (css :display :flex :gap "12px")}
       [l/cancel-button {:size :m :class (css :flex 1) :on-click close}]
       [styled-button {:variant :primary :tint :red :size :m :class (css :flex 1) :disabled? busy?
                       :on-click #(flow/dispatch :account.state.invitations/leave)}
        [centered "Leave workspace"]]]]]))

(defmethod root-views/modal-view* :account.state.invitations/leave [_ & _] [leave-modal])
