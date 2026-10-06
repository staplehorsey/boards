(ns editor.spelling.settings
  "Opening the Spelling settings dialog (its view is editor.spelling.settings.views).
  Original: the modal id UOg, set with app.root.state/set-modal-view (iG)."
  (:require [app.root.state :as root]
            [uni.flow :as flow]))

(def dialog-id :editor.spelling.settings/dialog)

(defn open [db] (root/set-modal-view db dialog-id))

(flow/reg-event ::open open)
