(ns board.multiplayer.api
  "What other modules say about showing other people on the board. Original:
  board.multiplayer.api (main.js:392326, 399689)."
  (:require [board.multiplayer.state :as mp]
            [uni.flow :as flow]))

;; True while any contributing module hides the others' cursors, or their
;; selection outlines (the object overlays). The user's own setting hides
;; both; so does presenting. Original: force-hide-cursors? (pWc) and
;; force-hide-object-overlays? (oWc).
(flow/reg-multi-sub ::force-hide-cursors? (fn [inputs] (boolean (some identity (vals inputs)))))
(flow/reg-multi-sub ::force-hide-object-overlays? (fn [inputs] (boolean (some identity (vals inputs)))))

(doseq [sub [::force-hide-cursors? ::force-hide-object-overlays?]]
  (flow/reg-multi-sub-input sub ::hide-multiplayer-setting (fn [_vk] [::mp/hide-multiplayer-setting])))
