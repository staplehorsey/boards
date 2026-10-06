(ns board.plan.note.canvas
  "A note on the canvas: its footer of badges drawn over the tile, its cursor
  and what a click does. Original: board.plan.note.canvas (draw-footer-badge,
  p1g) and the :note methods of board.canvas.draw and board.canvas.events
  (main.js:491976-492063, 313987-314060, 271223-271278).
  A note in an embedded board is a link: the pointer shows it and a click
  opens the note (qK is the viewport's :embed?). So does a click in a board
  that can't be edited."
  (:require [account.avatar.state]
            [account.state.user]
            [board.canvas.draw :as draw]
            [board.canvas.events :as events]
            [board.comment.state :as comments]
            [board.hover.state]
            [board.input.state]
            [board.plan.note.object :as object]
            [board.plan.note.state :as state]
            [board.viewport.state]
            [items.state :as items]
            [items.state.access]
            [geom.rect :as rect]
            [red.canvas.draw :as canvas-draw]
            [red.content-size]
            [theme.model.token :as token]
            [theme.state]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; The footer

(defn- badge-opacity
  "How strong a badge is drawn, more under the pointer. Original: kqf."
  [color hover?]
  (if (= "#FFFFFF" color) (if hover? 1 0.85) (if hover? 0.8 0.6)))

(def ^:private description-path
  "M4.08643 5.21875C4.17639 5.08691 4.328 5 4.5 5H15.5C15.7761 5 16 5.22363 16 5.5V6.5C16 6.66113 15.924 6.80371 15.8059 6.89551C15.7213 6.96094 15.6152 7 15.5 7H4.5C4.36609 7 4.24451 6.94727 4.15479 6.86133C4.05945 6.77051 4 6.64258 4 6.5V5.5C4 5.39551 4.03186 5.29883 4.08643 5.21875ZM4 9.5C4 9.22363 4.22388 9 4.5 9H11.5C11.6577 9 11.7985 9.07324 11.8901 9.1875C11.9589 9.27344 12 9.38184 12 9.5V10.5C12 10.6104 11.964 10.7129 11.9031 10.7959C11.8121 10.9199 11.6654 11 11.5 11H4.5C4.22388 11 4 10.7764 4 10.5V9.5ZM4.5 13C4.22388 13 4 13.2236 4 13.5V14.5C4 14.7764 4.22388 15 4.5 15H13.5C13.7761 15 14 14.7764 14 14.5V13.5C14 13.3574 13.9406 13.2295 13.8452 13.1387C13.7555 13.0527 13.6339 13 13.5 13H4.5Z")

(def ^:private eye-paths
  ["M2.1343 7C2.59273 7.64309 3.47723 8.76781 4.69158 9.79094C6.13451 11.0067 7.94757 12 10 12C12.0524 12 13.8655 11.0067 15.3084 9.79094C16.5228 8.76781 17.4073 7.64309 17.8657 7C17.4073 6.35691 16.5228 5.23219 15.3084 4.20906C13.8655 2.99333 12.0524 2 10 2C7.94757 2 6.13451 2.99333 4.69158 4.20906C3.47723 5.23219 2.59273 6.35691 2.1343 7ZM3.38543 2.68499C5.01578 1.31136 7.27892 0 10 0C12.7211 0 14.9842 1.31136 16.6146 2.68499C18.2515 4.06417 19.347 5.58589 19.7547 6.1952C20.0818 6.6841 20.0818 7.31589 19.7547 7.8048C19.347 8.41411 18.2515 9.93583 16.6146 11.315C14.9842 12.6886 12.7211 14 10 14C7.27892 14 5.01578 12.6886 3.38543 11.315C1.7485 9.93583 0.653021 8.41411 0.245342 7.8048C-0.0817798 7.3159 -0.0817816 6.68411 0.245342 6.1952C0.65302 5.58589 1.74849 4.06417 3.38543 2.68499Z"
   "M10 8C10.5523 8 11 7.55228 11 7C11 6.44772 10.5523 6 10 6C9.44772 6 9 6.44772 9 7C9 7.55228 9.44772 8 10 8ZM10 10C11.6569 10 13 8.65685 13 7C13 5.34315 11.6569 4 10 4C8.34315 4 7 5.34315 7 7C7 8.65685 8.34315 10 10 10Z"])

(def ^:private comment-fill-d "M3 2C1.9 2 1 2.9 1 4V16.5C1 17.7 2.4 18.4 3.4 17.7L5.7 16H17C18.1 16 19 15.1 19 14V4C19 2.9 18.1 2 17 2H3Z")
(def ^:private comment-outline-d "M5.7 15H5.37055L5.10561 15.1958L2.8185 16.8863C2.64813 17.0014 2.44711 17.0055 2.27221 16.9181C2.09594 16.8299 2 16.6784 2 16.5V4C2 3.45228 2.45228 3 3 3H17C17.5477 3 18 3.45228 18 4V14C18 14.5477 17.5477 15 17 15H5.7Z")

(defn- translate [{:keys [x y]} dy] (str "translate(" x " " (+ y dy) ")"))

(defn- badge-gfx
  "One badge of the footer in `rect`, in `color`. Original: draw-footer-badge's
  methods (lqf, mqf, nqf, tqf/rqf)."
  [[kind arg] rect color hover?]
  (let [o (badge-opacity color hover?)]
    (case kind
      :description [:g {:transform (translate rect 0)}
                    [:rect (assoc object/badge-size :x 0 :y 0 :fill-opacity 0)]
                    [:path {:fill-opacity o :fill color :d description-path}]]
      :watching [:g {:transform (translate rect 3)}
                 (for [[i d] (map-indexed vector eye-paths)]
                   ^{:key i} [:path {:fill-rule "evenodd" :fill color :fill-opacity o :d d}])]
      :comments (let [n arg filled? (pos? n)]
                  [:g
                   [:rect (assoc rect :fill-opacity 0)]
                   [:path {:fill (if filled? color :none) :fill-opacity (when filled? o)
                           :stroke (if filled? :none color) :stroke-opacity (when-not filled? o) :stroke-width 2
                           :transform (translate rect 0) :d (if filled? comment-fill-d comment-outline-d)}]
                   (when filled?
                     [:text {:text-anchor :middle :x (+ (:x rect) (/ (:width rect) 2)) :y (+ (:y rect) (/ (:height rect) 2) 2)
                             :fill "#FFFFFF" :font-family "Dinsical, system-ui, sans-serif" :font-size 10 :font-weight :bold}
                      (str n)])])
      :checklist-status (let [{:keys [total completed]} arg]
                          [:g [:rect (assoc rect :fill-opacity 0)]
                           [:text {:text-anchor :middle :x (+ (:x rect) (/ (:width rect) 2)) :y (+ (:y rect) 13)
                                   :fill color :fill-opacity o :font-family "Dinsical, system-ui, sans-serif"
                                   :font-size 11 :font-weight 500}
                            (str completed "/" total)]])
      :assignee (draw/avatar-gfx arg rect nil)
      nil)))

(defn footer-gfx
  "The footer drawn over `object`: its fade and badges, `hover-pos` being
  where the pointer is and `avatar` giving a user's avatar. Original: p1g."
  [object {:keys [theme badges hover-pos avatar]}]
  (when (seq badges)
    (let [{:keys [footer] rects :badges} (object/footer-rects object (count badges))
          color (object/color object)
          bg (token/token->csscol :card-bg color theme :light)
          badge-color (token/token->csscol :card-badge color theme :light)
          id (str "note-fade-" (:item-id object))]
      (into [:g
             [:defs [:linearGradient {:id id :gradientUnits "userSpaceOnUse" :x1 (- (:x footer) 20) :x2 (:x footer) :y1 0 :y2 0}
                     [:stop {:offset 0 :stop-color bg :stop-opacity 0}]
                     [:stop {:offset 1 :stop-color bg :stop-opacity 1}]]]
             [:rect {:x (- (:x footer) 20) :y (:y footer) :width (+ 20 (:width footer)) :height (:height footer)
                     :fill (str "url(#" id ")")}]]
            (map (fn [[kind arg :as badge] r]
                   (badge-gfx (if (= :assignee kind) [:assignee (avatar arg)] badge)
                              r badge-color (boolean (and hover-pos (rect/contains-point? r hover-pos)))))
                 badges rects)))))

;; ---------------------------------------------------------------------------
;; Drawing

(defn unread-comment-count
  "How many comments of its most unread thread the note has unread, or nil
  when it has no threads (a note with threads shows the badge, filled while
  some thread has unread comments). Original: unread-count-for-note (erf)
  over the unread counts of the threads on the note."
  [vk children note-id]
  (let [roots (filter #(= note-id (get-in % [:data :attached-to-id])) (comments/threads-in children))]
    (when (seq roots)
      (apply max (map #(<sub ::comments/unread-count vk (:item-id %)) roots)))))

(defmethod draw/object-deps :note [vk object & _]
  ;; Original: rRf.
  (let [id (:item-id object)]
    {:badges (object/badges object {:user-id (<sub :account.state.user/user-id)
                                    :comment-count (unread-comment-count vk (<sub :items.state/parent-children (:file-id vk)) id)})
     :mouse-pos (when (= id (<sub :board.hover.state/top-hover-object-id vk)) (<sub :board.viewport.state/pointer-pos vk))
     :theme (<sub :theme.state/theme (:file-id vk))}))

(defmethod draw/shadow :note [ctx object]
  ;; The tile's own shadow. Original: X2 (a rounded rect of radius 2).
  ((get-method draw/shadow :simple-note) ctx object))

(defmethod draw/draw-object :note [ctx object rect deps flags scale on-load]
  ;; A note being edited is drawn by the editor. Original: cYh, dRf.
  (when-not (:input? deps)
    (let [drawn ((get-method draw/draw-object :default) ctx object rect deps flags scale on-load)]
      (when (and drawn (seq (:badges deps)))
        (canvas-draw/draw! ctx (footer-gfx object {:theme (:theme deps) :badges (:badges deps) :hover-pos (:mouse-pos deps)
                                                   :avatar #(flow/sub @flow/app-db :account.avatar.state/user-avatar %)})
                           :color-mapping (:color-mapping flags) :on-load on-load))
      drawn)))

;; ---------------------------------------------------------------------------
;; Pointer

(defmethod draw/cursor :note [vk _object _pos]
  ;; Original: j$g, over a note that is a link (qK: an embedded board's).
  (when (:embed? vk) :pointer))

(defmethod events/clickable-in-pan-mode? :note [_ _ _] true)

(defmethod events/on-mouse-up :note [vk object _e _pos]
  ;; A note opens on a click when it's a link or the board can't be edited
  ;; (or the screen is small). Original: neh.
  (let [db @flow/app-db]
    (when (or (:embed? vk)
              (not (flow/sub db :items.state.access/can-write-content? (:file-id vk)))
              (flow/sub db :red.content-size/mini?))
      (flow/dispatch ::state/open-note-modal vk (:item-id object)))
    nil))
