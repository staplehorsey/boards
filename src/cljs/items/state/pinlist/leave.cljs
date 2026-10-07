(ns items.state.pinlist.leave
  "A guest gives back a board or folder someone shared with them: Leave
  <board> in its menus, after \"Leave this board?\". Original:
  items.state.pinlist.leave (can-leave-item? nDe, leave-item qDe over
  guests.leave-item, then leave-item-success pDe), the confirmation zDe and
  the menu items qSe and dhi."
  (:require [app.api :as api]
            [app.server :as server]
            [app.snackbar.state]
            [items.model :as model]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn can-leave-item?
  "Whether the user is a guest of `item-id`: the shared item of the guest
  workspace open (not a member's own). Original: nDe."
  [workspace item-id]
  (boolean (and (:guest workspace) (some? item-id) (= (str item-id) (str (:shared-item-id workspace))))))

(flow/reg-sub ::can-leave-item?
              (fn [workspace item-id] (can-leave-item? workspace item-id))
              [:workspace.state.get/active-workspace])

(defn- leave-item-success
  "Back to the user's own workspace, or (a visitor, who has none) to sign in.
  Original: pDe."
  [db]
  (if-let [own (some #(when-not (:guest %) %) (get-in db [:user :workspaces]))]
    (server/switch-workspace! (:workspace-id own))
    (api/go-to-login!))
  db)

(flow/reg-event ::leave-item-success leave-item-success)

(defn leave-item
  "Original: qDe."
  [db item-id]
  (-> (api/call! "guests.leave-item" {:item-id item-id})
      (.then #(flow/dispatch ::leave-item-success))
      (.catch #(flow/dispatch :app.snackbar.state/show-snackbar
                              {:title (or (some-> % :body :message) "Couldn't leave it") :icon :warning-20})))
  db)

(flow/reg-event ::leave-item leave-item)

(defn confirm-leave!
  "Asks \"Leave this board?\" first. Original: zDe."
  [item]
  (let [kind (model/item-type-name item)]
    (when (js/confirm (str "Leave this " kind "?\n\nYou’ll lose access to this " kind
                           ". To get it back, someone will need to share it with you again."))
      (flow/dispatch ::leave-item (:item-id item)))))
