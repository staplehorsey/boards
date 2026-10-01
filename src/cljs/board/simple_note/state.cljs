(ns board.simple-note.state
  "The sticky note tool. Original: $5 (main.js:461599-461621)."
  (:require [account.state.user]
            [board.contextbar.state.frame :as frame]
            [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :simple-note [k]
  {:key k :type :simple-note :icon :obj-sticky-20 :cursor add/crosshair-cursor :tooltip "Sticky note"
   :no-object-select? true :shortcut ["N"]})

;; The original also records a :toolbar-item-select usage event (AC); the
;; local app sends usage events nowhere.
(flow/reg-event ::select-simple-note-tool (fn [db & {:as opts}] (add/select-placement-tool db :simple-note opts)))

(flow/reg-sub ::last-color-choice ::last-color-choice)

(defn set-last-color-choice
  "Original: v3d."
  [db color]
  (assoc db ::last-color-choice color))

(flow/reg-event ::set-last-color-choice set-last-color-choice)

;; TODO(port): the saved default color (w3d) of the board.
(flow/reg-sub ::active-color (fn [last-choice] (or last-choice :dark-purple)) [::last-color-choice])

(def colors
  "The sticky note palette in toolbar order. Original: $W.SGb.
  TODO(port): the theme's custom colors (QGb)."
  [:white :light-gray :silver :default :blue :whimsy-blue :dark-purple :purple :green :dark-green :brown
   :pale-red :red :orange :yellow])

(defmethod add/new-object-data :simple-note [_ db]
  ;; Original: A3d and C3d (the saved default style).
  {:object-type :simple-note
   :content {(random-uuid) {:tag :p :idx "12" :content []}}
   :rect {:width 240 :height 240}
   :style {:color (or (::last-color-choice db) :dark-purple)
           :autosize-text? true :show-author? true :font-size :l1}
   :autosize true
   :v 91
   :ideal-size {:width 240 :height 240}
   :follower-ids (set (keep identity [(flow/sub db :account.state.user/user-id)]))
   :hitboxes nil
   :ref-item-deps nil})


;; Original: YUm :simple-note via :board.simple-note.state/show-quickadd?.
;; TODO(port): hidden while voting is in progress (:board.voting.*).
(defmethod frame/quickadd-visible? :simple-note [_ _] true)
