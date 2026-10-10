(ns board.attachment.deleted-overlay
  "What a picture or video attachment whose file is gone shows over its place
  on the board: a notice that the content is no longer available (or why a copy
  of it could not be made). Original: p$g and o$g (main.js:317670, 317659), with
  TUe for the objects and kKh and nKh for the notice (main.js:310562, 310633).
  The notice's \"Learn more\" link goes to the original's help center, which
  is not shipped."
  (:require [board.attachment.model :as model]
            [common.icon :refer [icon]]
            [items.state]
            [uni.flow :as flow :refer [<sub]]))

(defn deleted-media?
  "Whether `object` is a picture or video attachment whose file was deleted. Original: TUe."
  [object]
  (and (= :attachment (get-in object [:data :object-type]))
       (not (get-in object [:data :deleted]))
       (model/media? object)
       (= :deleted (:state (model/attachment object)))))

(defn message
  "Why the content isn't there, by the attachment's :reason. Original: nKh."
  [reason]
  (case reason
    :no-access "Unable to copy attachment: you do not have access to the original"
    :attachment-size-limit "Unable to copy attachment: source file is too large"
    :attachment-storage-limit "Unable to copy attachment: destination workspace has run out of storage"
    "This content is no longer available"))

(flow/reg-sub ::deleted-attachments
              ;; Original: TUe over the board's objects.
              (fn [children _vk] (vec (filter deleted-media? (vals children))))
              (fn [vk] [:items.state/children-of-kind (:file-id vk) :object :attachment]))

(defn- notice
  "The notice: an icon and the message over the attachment's rect. Original: kKh."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        reason (:reason (model/attachment object))]
    [:foreignObject {:x x :y y :width width :height height :data-wc "deleted-attachment"}
     [:div {:style {:display "flex" :flex-direction "column" :align-items "center" :justify-content "center"
                    :gap "8px" :width "100%" :height "100%" :text-align "center" :box-sizing "border-box"
                    :padding "8px" :overflow "hidden" :background-color "#F0F4F7" :color "#6B7885"}}
      [icon {:icon :delete-outline-20}]
      [:span {:style {:font-size "14px"}} (message reason)]]]))

(defn deleted-attachments
  "The notices of the board's deleted attachments, in board coordinates (inside
  the overlay's svg). Original: p$g."
  [vk]
  (when-let [objects (seq (<sub ::deleted-attachments vk))]
    (into [:g]
          (for [o objects] ^{:key (:item-id o)} [notice o]))))
