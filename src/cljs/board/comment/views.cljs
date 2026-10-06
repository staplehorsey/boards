(ns board.comment.views
  "Comment badges on the board. Original: Z_h (main.js:342622) with the badge
  shadow filters (y_h, O_h, pQf).
  The badges are in board.comment.box. TODO(port): clusters of badges (S_h): the
  reference only overlaps badges at 100%-50% zoom, so they need more threads
  than the local app lets one make."
  (:require [board.comment.box :as box]
            [board.comment.state]
            [board.present.api]
            [board.viewport.state :as viewport]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defn- drop-shadow-filter
  "Original: pQf."
  [attrs shadows]
  (into [:filter attrs]
        (for [{:keys [x y blur opacity color]} shadows]
          [:feDropShadow {:dx x :dy y :stdDeviation blur :flood-opacity opacity :flood-color (or color "#000000")}])))

(defn- badge-defs
  "Original: y_h."
  [z]
  [:defs
   (drop-shadow-filter {:id "badge-shadow-resting"} [{:x 0 :y 0 :blur (z 0.5) :opacity 0.08} {:x 0 :y (z 2) :blur (z 1) :opacity 0.1}])
   (drop-shadow-filter {:id "badge-shadow-hover"} [{:x 0 :y 0 :blur (z 0.5) :opacity 0.08} {:x 0 :y (z 2) :blur (z 1) :opacity 0.15}])])

(defn- cluster-defs
  "Original: O_h."
  [z]
  (let [box {:width "150%" :height "150%" :x "-30%" :y "-30%"}]
    [:defs
     (drop-shadow-filter (merge {:id "cluster-badge-shadow-resting"} box)
                         [{:x 0 :y (z 2) :blur (z 4) :opacity 0.12} {:x 0 :y (z 1) :blur (z 3) :opacity 0.08}
                          {:x 0 :y (z 1) :blur (z 2) :opacity 0.04}])
     (drop-shadow-filter (merge {:id "cluster-badge-shadow-hover"} box)
                         [{:x 0 :y (z 4) :blur (z 5) :opacity 0.14} {:x 0 :y (z 2) :blur (z 4) :opacity 0.1}
                          {:x 0 :y (z 2) :blur (z 3) :opacity 0.08}])]))

(defn comments-overlay
  "Original: Z_h."
  [vk]
  (when-not (<sub :board.present.api/presenting? vk)
    (let [zoom (<sub ::viewport/zoom vk)
          z #(* % zoom)]
      [:g {:class (cx (css :pointer-events :all) (css :user-select :none)) :data-wc "comments-overlay"}
       [badge-defs z]
       (for [root (<sub :board.comment.state/threads vk)]
         ^{:key (:item-id root)} [box/badge vk root zoom])
       [box/pending-badge vk zoom]
       [cluster-defs z]])))
