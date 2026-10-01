(ns editor.spelling.state
  "Spellchecking of an editor's blocks. Original: editor.spelling.state
  (main.js:232064, 455811-455842).
  TODO(port): the dictionary (app.spellcheck) and finding mistakes; blocks
  are only tracked as dirty and cleaned."
  (:require [uni.flow :as flow]))

(defn mark-all-blocks-dirty
  "Original: F_d (it then queues spellcheck-dirty-blocks with dispatch-next,
  which the original doesn't trace; the check itself finds nothing here)."
  [db editor-id]
  (assoc-in db [::root editor-id :all-dirty?] true))

(flow/reg-event ::mark-all-blocks-dirty mark-all-blocks-dirty)

(defn spellcheck-dirty-blocks
  "Original: M_d."
  [db editor-id & _]
  (update db ::root dissoc editor-id))

(flow/reg-event ::spellcheck-dirty-blocks spellcheck-dirty-blocks)
