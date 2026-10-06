(ns board.toolbar.api
  "Whether the board toolbar shows."
  (:require [items.state.access]
            [uni.flow :as flow]))

(flow/reg-sub ::user-hide-toolbar? ::user-hide-toolbar?)
(flow/reg-multi-sub ::force-hide-toolbar? (fn [inputs] (boolean (some identity (vals inputs)))))

;; Writers see the full toolbar; commenters and viewers (of boards that aren't
;; removed) see the comment and view toolbars. Original: Zyd (main.js:232350).
;; Editing in a sandbox (:file.state.sandbox/sandbox-edit?) also shows it in the
;; original; there are no sandboxes here (our server has no anonymous editing).
(flow/reg-sub ::show-toolbar?
              (fn [{:keys [writable? can-comment? view-only? removed? user-hide-toolbar? force-hide-toolbar?]} _]
                (and (or writable? (and (or can-comment? view-only?) (not removed?)))
                     (not user-hide-toolbar?) (not force-hide-toolbar?)))
              (fn [{:keys [file-id] :as vk}]
                {:writable? [:items.state.access/can-write-content? file-id]
                 :can-comment? [:items.state.access/can-comment? file-id]
                 :view-only? [:items.state.access/view? file-id]
                 :removed? [:items.state.access/removed? file-id]
                 :user-hide-toolbar? [::user-hide-toolbar?]
                 :force-hide-toolbar? [::force-hide-toolbar? vk]}))
