(ns editor.selection.move
  "Moving the editor's caret with the keyboard. Original:
  editor.selection.move (keyboard-move, kS).
  TODO(port): the original moves its own selection (by character, word,
  line and line boundary); the board editor lets the browser move the DOM
  selection, and the event only records the move."
  (:require [uni.flow :as flow]))

(defn keyboard-move
  "Original: kS. The DOM selection has moved already."
  [db _editor-id _direction _unit _extend?]
  db)

(flow/reg-event ::keyboard-move keyboard-move)
