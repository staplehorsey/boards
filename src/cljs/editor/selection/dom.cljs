(ns editor.selection.dom
  "Syncing the editor selection to the DOM selection. Original:
  editor.selection.dom (main.js:222747)."
  (:require [editor.core.state.dimensions]
            [uni.flow :as flow]))

(defn sync-selection!
  "Original: HFd. The minimal editor keeps the caret in the DOM already."
  [db editor-id & _]
  (when-not (flow/sub db :editor.core.state.dimensions/measured-editor editor-id)
    (js/console.warn "Unable to sync selection. Editor has not been measured yet. This is probably a race condition."))
  db)

(flow/reg-event ::sync-selection! sync-selection!)
