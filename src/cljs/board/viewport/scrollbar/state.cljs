(ns board.viewport.scrollbar.state
  "The board's scrollbars: when they show, how long the thumbs are and where
  they sit, and what is remembered while one is dragged. Original:
  board.viewport.scrollbar.state (G1h-R1h; main.js:343037-343123)."
  (:require [board.object.state.bounds :as bounds]
            [board.viewport-data.state :as data]
            [board.viewport.scrollbar.api]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(flow/reg-sub ::dragging-state
              ;; Original: G1h.
              (fn [d _] (::dragging d))
              (fn [vk] [:board.viewport-data.state/viewport-data vk]))

(defn set-dragging-state
  "Original: H1h."
  [db vk state]
  (data/update-viewport db vk assoc ::dragging state))

(defn clear-dragging-state
  "Original: I1h."
  [db vk]
  (data/update-viewport db vk dissoc ::dragging))

(flow/reg-event ::set-dragging-state set-dragging-state)
(flow/reg-event ::clear-dragging-state clear-dragging-state)

(flow/reg-sub ::scrollable-content-rect
              ;; The rect around the objects (none on an empty board). Original: J1h.
              (fn [r _] r)
              (fn [{:keys [file-id]}] [::bounds/get-content-bounding-rect file-id :no-garbage-rect? true]))

(defn- valid-rect? [r] (and (rect/rect? r) (pos? (:width r)) (pos? (:height r))))

(defn- within?
  "Whether `inner` lies inside `outer` along `orientation`. Original: oZa, pZa."
  [orientation inner outer]
  (if (and inner outer)
    (case orientation
      :horizontal (and (>= (rect/left inner) (rect/left outer)) (<= (rect/right inner) (rect/right outer)))
      :vertical (and (>= (rect/top inner) (rect/top outer)) (<= (rect/bottom inner) (rect/bottom outer))))
    (boolean (or inner outer))))

(flow/reg-sub ::scrollbar-visible?
              ;; Whether the scrollbar of `orientation` shows: not while hidden,
              ;; and when the content reaches past the view that way, or the
              ;; scrollbar is being dragged. Original: L1h.
              (fn [{:keys [hide? content visible dragging]} _ orientation]
                (and (not hide?)
                     (or (= orientation (:orientation dragging))
                         (boolean (and (valid-rect? content) (not (within? orientation content visible)))))))
              (fn [vk _]
                {:hide? [:board.viewport.scrollbar.api/hide-scrollbars?]
                 :content [::scrollable-content-rect vk]
                 :visible [::viewport/visible-canvas-rect vk]
                 :dragging [::dragging-state vk]}))

(defn- dimension [orientation r]
  (case orientation :horizontal (:width r) :vertical (:height r)))

(flow/reg-sub ::thumb-size
              ;; The length of the thumb in pixels (at least 50): kept while
              ;; it is dragged. Original: O1h.
              (fn [{:keys [dragging content size visible zoom]} _ orientation]
                (or (:thumb-size dragging)
                    (let [union (rect/bounding-rect [content visible])
                          track (- (dimension orientation size) 30)]
                      (max 50 (* (/ track (/ (dimension orientation union) zoom)) track)))))
              (fn [vk _]
                {:dragging [::dragging-state vk]
                 :content [::scrollable-content-rect vk]
                 :visible [::viewport/visible-canvas-rect vk]
                 :size [::viewport/viewport-size vk]
                 :zoom [::viewport/zoom vk]}))

(flow/reg-sub ::thumb-position
              ;; Where the thumb starts, in pixels, within the track 15px in
              ;; from each end. Original: R1h.
              (fn [{:keys [dragging content visible size thumb-size]} _ orientation]
                (let [union (or (:content-rect dragging) (rect/bounding-rect [content visible]))
                      [start dim] (case orientation :horizontal [rect/left :width] :vertical [rect/top :height])
                      view-len (dim size)
                      scrolled (- (start visible) (start union))
                      room (- (dim union) (dim visible))]
                  (rect/clamp (+ 15 (* (if (pos? room) (/ scrolled room) 0) (- view-len 30 thumb-size)))
                              15 (- view-len thumb-size 15))))
              (fn [vk orientation]
                {:dragging [::dragging-state vk]
                 :content [::scrollable-content-rect vk]
                 :visible [::viewport/visible-canvas-rect vk]
                 :size [::viewport/viewport-size vk]
                 :thumb-size [::thumb-size vk orientation]}))
