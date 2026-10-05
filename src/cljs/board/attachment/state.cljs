(ns board.attachment.state
  "File uploads to a board: the File and Video tools open the board's hidden
  file input. Original: board.attachment.state (the :attachment and
  :attachment/video pri-tools, main.js:469223-469228) and vRg / uRg
  (main.js:310716-310729).
  TODO(port): adding the picked files (:board.attachment.state/add-files)."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [items.model]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :attachment [k]
  {:key k :type :attachment :icon :paperclip-20 :cursor add/crosshair-cursor :tooltip "File"})

(defmethod tool/pri-tool :attachment/video [k]
  {:key k :type :attachment/video :icon :obj-video-20 :cursor add/crosshair-cursor :tooltip "Video"})

(defn open-file-input!
  "Clicks viewport `vk`'s hidden file input of `kind` (:file or :image).
  Original: uRg."
  [{:keys [file-id]} kind]
  (some-> (js/document.getElementById (str "upload-" (name kind) "-" (items.model/short-id file-id))) .click))

(defn pick-files!
  "Opens the file picker, then leaves the active tool. Original: vRg. (Its
  :toolbar-item-select usage event goes nowhere locally.)"
  [vk & {:keys [type] :or {type :file}}]
  (open-file-input! vk type)
  (flow/dispatch :board.tool.state/unset-pri-tool))
