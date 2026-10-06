(ns common.avatar
  "A user's avatar: a circle in the user's color holding their photo or their
  initials. Original: $W.KT (main.js:454864-454960) with its parts ZSd (the
  color circle) and $Sd (the initials)."
  (:require [board.multiplayer.state :as mp]))

(defn avatar
  "Props: :avatar (the user's avatar map: :id or :user-id, :color, :initials,
  :name, optional :photo-url), :size (the width and height in px, 32 by
  default) and :class. Original: KT."
  [{:keys [avatar size class] :or {size 32}}]
  (let [{:keys [color initials photo-url name] :as av} avatar
        color (or color (mp/user-color (or (:user-id av) (:id av))))]
    [:span {:class (str "us-697757cf us-2f32db7d us-9bf275d2 us-cdd54229 " class)
            :style {"--avatar-inner-size" (str size "px") :width (str size "px") :height (str size "px")}}
     [:span {:class "us-4bff2973 us-095ad1d2 us-53606eab us-18c54492 us-4a6deca1 us-d2af444c us-a3eef560"}
      [:span {:class "avatar-color-circle us-29a0b051 us-697757cf us-2c0f3c06 us-a7b331c0 us-4f9e728c us-4275dd15 us-638377f9 us-14d2eb58"
              :style {:background-color color}}]
      (if photo-url
        [:img {:alt (str "Photo of " name) :src photo-url :draggable false
               :class "us-638377f9 us-4f9e728c us-4275dd15 us-81c5d104 us-9ca0a96c"}]
        [:span {:class "us-4bff2973 us-3a7d77d5 us-16a2eb64 us-51e6b99c us-3cab86ec us-438d3d57"} initials])]]))
