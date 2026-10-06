(ns board.mindmap.canvas
  "A mind map node's buttons on the canvas: when the collapse button shows,
  and presses on it and on a collapsed node's badge. Original:
  board.mindmap.canvas (S_g, H_g, I_g, K_g; main.js:491690-491760)."
  (:require [board.hover.state]
            [board.mindmap.gfx :as gfx]
            [board.mindmap.state]
            [board.selection.state]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(defn on-collapse-button?
  "Whether board point `pos` is on the node's collapse button. Original: H_g."
  [db object pos]
  (and (flow/sub db :board.mindmap.state/has-collapse-button? object)
       (gfx/in-circle? (gfx/collapse-button object false) pos)))

(defn on-collapsed-badge?
  "Whether `pos` is on a collapsed node's count badge. Original: I_g."
  [object {:keys [x y]}]
  (and (gfx/collapsed? object)
       (let [r (gfx/collapsed-badge-rect object false)]
         (and (<= (:x r) x (+ (:x r) (:width r))) (<= (:y r) y (+ (:y r) (:height r)))))))

(defn link-button-circle
  "The node's link button, 20 wide and centered that far in from the right
  edge (px 20 at the root, 9 below), when it has a link. Original: Zmf."
  [object]
  (let [u (get-in object [:data :url])]
    (when (and (string? u) (seq u))
      (when-let [{:keys [x y width height]} (get-in object [:data :rect])]
        {:cx (- (+ x width) (if (zero? (get-in object [:data :level] 0)) 20 9) 10) :cy (+ y (/ height 2)) :r 10}))))

(defn on-link-button?
  "Whether `pos` is on the node's link button. Original: J_g."
  [object pos]
  (some-> (link-button-circle object) (gfx/in-circle? pos)))

(defn on-button?
  "Whether `pos` is on one of the node's buttons. Original: K_g."
  [db object pos]
  (or (on-collapse-button? db object pos) (on-collapsed-badge? object pos) (boolean (on-link-button? object pos))))

(flow/reg-sub ::show-collapse-button?
              ;; A node with children shows its collapse button while it is the
              ;; only selected object, or while the pointer is over it within 40
              ;; of the button. Original: S_g with G_g.
              (fn [db vk object]
                (let [id (:item-id object)]
                  (boolean
                   (and (flow/sub db :board.mindmap.state/has-collapse-button? object)
                        (or (flow/sub db :board.selection.state/selected-only-object-id? vk id)
                            (and (= id (flow/sub db :board.hover.state/top-hover-object-id vk))
                                 (when-let [p @viewport/pointer-window-pos]
                                   (gfx/in-circle? (gfx/collapse-button object false)
                                                   (flow/sub db ::viewport/window->board-pos vk p) 30)))))))))
