(ns board.comment.views
  "Comment badges on the board. Original: Z_h (main.js:342622) with the badge
  shadow filters (y_h, O_h, pQf).
  The badges are in board.comment.box. Where threads overlap their badges
  make clusters (S_h, board.comment.cluster): a round badge with the avatars
  of up to three of the threads, purple while any is unread, which opens to
  a column of the badges (L_h) with a button on top that closes it (I_h)."
  (:require [board.comment.box :as box]
            [board.comment.cluster :as cluster]
            [board.comment.state :as state]
            [board.present.api]
            [board.viewport.state :as viewport]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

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

(defn- member-threads
  "The threads of `cluster`, oldest first. Original: d_h with the cluster's ids."
  [threads cluster]
  (filterv #(contains? (:ids cluster) (:item-id %)) threads))

(defn- avatar-circle
  "A member's avatar in a collapsed cluster: a badge-like circle of radius `k`. Original: C_h."
  [{:keys [x y]} k user-id]
  [:g {:pointer-events "none"}
   [:circle {:cx x :cy y :r k :style {:fill "var(--us-bg-panel-de7da6f4)"}}]
   [:circle {:cx x :cy y :r (* 0.85 k)}]
   [:text {:x x :y (+ y (* 0.3 k)) :fill "#FFFFFF" :font-size (* 0.8 k) :font-weight 500 :text-anchor "middle"}
    (box/initial user-id)]])

(defn- collapsed-cluster
  "A cluster as one round badge. Original: Q_h with its avatars M_h."
  [vk c zoom threads]
  (r/with-let [hover? (r/atom false)]
    (let [{:keys [x y]} (:pos c)
          members (member-threads threads c)
          unread? (boolean (some #(pos? (<sub ::state/unread-count vk (:item-id %))) members))
          radius (cluster/cluster-radius zoom)
          k (* radius (if unread? 0.335 0.5))
          ring (* k (if unread? 1.5 0.75))
          opacity (if (or unread? @hover?) 1 0.5)]
      [:g {:data-wc "comment-cluster" :data-count (count members) :data-unread unread?
           :class (cx (css :cursor :pointer) "us-9174a1b2")
           :on-mouse-enter #(reset! hover? true) :on-mouse-leave #(reset! hover? false)
           :on-mouse-down #(.stopPropagation %)
           :on-click (fn [^js e] (.stopPropagation e) (flow/dispatch ::state/click-cluster vk (:id c)))}
       [:g {:style {:opacity opacity}}
        [:circle {:cx x :cy y :r radius
                  :style {:fill (if unread? "oklch(51% 0.255129 301)" "var(--us-bg-panel-de7da6f4)")
                          :filter (str "url(\"#cluster-badge-shadow-" (if @hover? "hover" "resting") "\")")}}]
        (for [[m at] (map vector (take 3 members) (cluster/avatar-positions (:pos c) (count members) ring))]
          ^{:key (:item-id m)} [avatar-circle at (* 0.85 k) (get-in m [:data :user-id])])]])))

(defn- expanded-cluster
  "A cluster's badges in a column down from it, with a button above that
  closes it. Original: L_h with I_h."
  [vk c zoom threads]
  (let [{:keys [x y]} (:pos c)
        members (member-threads threads c)
        radius (* 12 zoom)]
    [:g {:data-wc "comment-cluster-expanded"}
     [:g {:class (css :cursor :pointer) :data-wc "comment-cluster-collapse" :aria-label "Collapse comments"
          :on-mouse-down #(.stopPropagation %)
          :on-click (fn [^js e] (.stopPropagation e) (flow/dispatch ::state/collapse-cluster))}
      [:circle {:cx x :cy (- y (* 40 zoom)) :r radius :style {:fill "var(--us-bg-panel-de7da6f4)" :filter "url(\"#cluster-badge-shadow-resting\")"}}]
      [:svg {:x (- x (* 8 zoom)) :y (- (- y (* 40 zoom)) (* 8 zoom)) :width (* 16 zoom) :height (* 16 zoom) :overflow "visible"}
       [:path {:d "M4 4l8 8M12 4l-8 8" :stroke "oklch(0.33 0.029558 248)" :stroke-width 1.5 :stroke-linecap "round" :fill "none"}]]]
     (for [[i m] (map-indexed vector members)]
       ^{:key (:item-id m)} [box/badge-for vk m zoom (cluster/expanded-position (:pos c) i zoom)])]))

(defn- cluster-view [vk c zoom threads]
  (if (<sub ::state/cluster-expanded? vk c)
    [expanded-cluster vk c zoom threads]
    [collapsed-cluster vk c zoom threads]))

(defn comments-overlay
  "Original: Z_h."
  [vk]
  (when-not (<sub :board.present.api/presenting? vk)
    (let [zoom (<sub ::viewport/zoom vk)
          z #(* % zoom)
          threads (<sub :board.comment.state/threads vk)
          clusters (<sub ::state/clusters vk)
          clustered (into #{} (mapcat :ids) clusters)]
      [:g {:class (cx (css :pointer-events :all) (css :user-select :none)) :data-wc "comments-overlay"}
       [badge-defs z]
       (for [root threads :when (not (contains? clustered (:item-id root)))]
         ^{:key (:item-id root)} [box/badge vk root zoom])
       [box/pending-badge vk zoom]
       [cluster-defs z]
       (for [c clusters]
         ^{:key (:id c)} [cluster-view vk c zoom threads])])))
