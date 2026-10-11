(ns common.avatar
  "A user's avatar: a circle in the user's color holding their photo or their
  initials. Original: $W.KT (main.js:454864-454960) with its parts ZSd (the
  color circle) and $Sd (the initials)."
  (:require [board.multiplayer.state :as mp]
            [clojure.string :as str]
            [uni.core :refer [css]]))

(defn initials
  "The initials of `name` when the avatar has none: the first letters of its
  first two words, or its first two letters. Original: Zqb."
  [name]
  (let [words (remove str/blank? (str/split (or name "") #"[\s@.]+"))]
    (str/upper-case
     (if (next words)
       (apply str (map first (take 2 words)))
       (subs (or (first words) "") 0 (min 2 (count (first words))))))))

(defn mask-next
  "The mask that cuts the next avatar's ring out of an avatar of `size` px,
  when the next one overlaps it by `overlap` px with a `gap` px ring.
  Original: cTd (the viewers' Pdi is (cTd 24 2 2))."
  [size gap overlap]
  (let [r (* 0.5 (+ size gap gap))]
    (str "radial-gradient(circle at " (int (- (* 1.5 size) overlap)) "px " (int (* 0.5 size)) "px, transparent "
         (int r) "px, black " (int (inc r)) "px)")))

(defn avatar
  "Props: :avatar (the user's avatar map: :id or :user-id, :color, :initials,
  :name, optional :photo-url), :size (the width and height in px, 32 by
  default), :class, :style, :photo-wrapper-style (on the circle: the mask of
  a stacked avatar), :container (:span by default; :button for a clickable
  one) and the container's other props (:on-click, :aria-label). Original: KT.
  The size is the `--avatar-size` variable the original's classes read, so
  the circle and the initials scale with it."
  [{:keys [avatar size class style photo-wrapper-style container] :or {size 32 container :span} :as props}]
  (let [{:keys [color photo-url name] :as av} avatar
        color (or color (mp/user-color (or (:user-id av) (:id av))))
        label (or (not-empty (:initials av)) (initials name))]
    [container (merge (dissoc props :avatar :size :class :style :photo-wrapper-style :container)
                      {:class (str "us-697757cf us-2f32db7d us-9bf275d2 us-cdd54229 " (when (:on-click props) (str (css :cursor :pointer) " ")) class)
                       :style (merge {"--avatar-size" (str size "px")} style)})
     [:span {:class "us-4bff2973 us-095ad1d2 us-53606eab us-18c54492 us-4a6deca1 us-d2af444c us-a3eef560"}
      [:span {:class "avatar-color-circle us-29a0b051 us-697757cf us-2c0f3c06 us-a7b331c0 us-4f9e728c us-4275dd15 us-638377f9 us-14d2eb58"
              :style (merge {:background-color color} photo-wrapper-style)}]
      (when photo-url
        [:img {:alt (str "Photo of " name) :src photo-url :draggable false
               :style photo-wrapper-style
               :class "us-638377f9 us-4f9e728c us-4275dd15 us-81c5d104 us-9ca0a96c"}])
      (when-not photo-url
        ;; (An anonymous animal, board.multiplayer.anonymous: an emoji, as big as the circle allows.)
        [:span {:class "us-4bff2973 us-3a7d77d5 us-16a2eb64 us-51e6b99c us-3cab86ec us-438d3d57"
                :style (when (.test (js/RegExp. "\\p{Extended_Pictographic}" "u") (str label))
                         {:font-size (str (js/Math.round (* 0.62 size)) "px") :line-height 1})}
         label])]]))
