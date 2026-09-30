(ns board.toolbar.api
  "Whether the board toolbar shows."
  (:require [items.state.access]
            [uni.flow :as flow]))

(flow/reg-sub ::user-hide-toolbar? ::user-hide-toolbar?)
(flow/reg-multi-sub ::force-hide-toolbar? (fn [inputs] (boolean (some identity (vals inputs)))))

;; TODO(port): the original also shows the toolbar to commenters and sandbox
;; editors (Zyd, main.js:232350); locally the owner can always edit.
(flow/reg-sub ::show-toolbar?
              (fn [{:keys [writable? user-hide-toolbar? force-hide-toolbar?]} _]
                (and writable? (not user-hide-toolbar?) (not force-hide-toolbar?)))
              (fn [{:keys [file-id] :as vk}]
                {:writable? [:items.state.access/can-write-content? file-id]
                 :user-hide-toolbar? [::user-hide-toolbar?]
                 :force-hide-toolbar? [::force-hide-toolbar? vk]}))
