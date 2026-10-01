(ns editor.plugin.hooks
  "Lifecycle hooks editor plugins subscribe to. Original: editor.plugin.hooks
  (main.js:218684).
  TODO(port): plugins (o6c runs each plugin's hook); none is ported yet."
  (:require [uni.flow :as flow]))

(defn on-first-measure
  "The editor was measured for the first time. Original: q6c."
  [db _editor-id]
  db)

(flow/reg-event ::on-first-measure on-first-measure)
