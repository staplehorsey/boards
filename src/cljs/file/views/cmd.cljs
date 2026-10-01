(ns file.views.cmd
  "A file's commands, by file type. Original: file.views.cmd
  (file-commands*, Zen; main.js:503855-503906).
  TODO(port): the default file commands (h6h)."
  (:require [file.model :as file]
            [items.views.cmd :as cmd]))

(defmulti file-commands*
  "Original: file-commands*."
  (fn [item] (file/file-type item)))

(defmethod file-commands* :default [_] nil)

(defmethod cmd/commands* :file [item] [file-commands* item])
