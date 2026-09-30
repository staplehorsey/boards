(ns board.file
  "Boards as files: their working copy holds object indexes alongside items."
  (:require [file.model :as file]
            [uni.core.vindex :as vindex]))

(defmethod file/init-file-woc :board [_]
  {:object-index (with-meta (vindex/empty-index) {:diff-atom true})
   :items {}
   :connector-index {}
   :children-index {}})
