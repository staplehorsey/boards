(ns board.link.canvas
  "Pointing at a link on the canvas: the hand over its address, a click that
  opens it; a video's play button, drawn on its card, which plays it. Original:
  the :link methods of j$g, $9g, geh and reh (main.js:498417-498433,
  330311-330340), xAh and nQf (main.js:279805, 330311)."
  (:require [board.canvas.draw :as draw]
            [board.canvas.events :as events]
            [board.input.state]
            [board.link.object :as link]
            [board.object.play-button :as play]
            [geom.rect :as rect]
            [red.canvas.draw :as canvas]
            [uni.flow :as flow]))

;; (board.link.state requires this namespace.)
(defn- link-state [k] (keyword "board.link.state" (name k)))

(defn- editing? [db vk object]
  (flow/sub db :board.input.state/is-input-object-id? (:item-id object) vk))

(defn- on-play-button?
  "Whether `pos` is on the play button of the link's card: it has a video that isn't playing, and
  isn't being worked on by the server. Original: xAh (with g8b)."
  [db vk object pos]
  (boolean (and (link/playable? object)
                (not (editing? db vk object))
                (not= (:item-id object) (flow/sub db (link-state :playing-object-id)))
                (not (flow/sub db (link-state :busy?) (:item-id object)))
                (rect/contains-point? (link/play-button object) pos))))

(defn- on-address?
  "Whether `pos` is over the link's address (or the play button of its video) and the link is not
  being edited. Original: zAh."
  [db vk object pos]
  (boolean (and (link/web-link? object)
                (or (some-> (get-in object [:data :text-rect]) (rect/contains-point? pos))
                    (on-play-button? db vk object pos))
                (not (editing? db vk object)))))

(defmethod events/clickable-in-pan-mode? :link [vk object pos]
  (on-address? @flow/app-db vk object pos))

(defmethod draw/cursor :link [vk object pos]
  (when (on-address? @flow/app-db vk object pos) :pointer))

(defn- middle-or-modified?
  "Original: t_a: the middle button, or the primary one with the platform's
  modifier."
  [^js e]
  (or (= 1 (.-button e)) (and (zero? (.-button e)) (or (.-ctrlKey e) (.-metaKey e)))))

(defmethod events/on-click :link [vk object ^js e pos]
  ;; A click on the address opens the link; a modified or middle click opens
  ;; it from the icon too. Original: geh.
  (let [db @flow/app-db]
    (cond
      ;; The play button plays the video on the card.
      (and (not= 2 (.-button e)) (not (middle-or-modified? e)) (on-play-button? db vk object pos))
      (do (flow/dispatch (link-state :play) (:item-id object))
          (.preventDefault e))

      (and (link/web-link? object)
           (not= 2 (.-button e))
           (or (and (middle-or-modified? e) (rect/contains-point? (get-in object [:data :rect]) pos))
               (rect/contains-point? (get-in object [:data :text-rect]) pos))
           (not (editing? db vk object)))
      (do (link/open! object)
          (.preventDefault e)))))

(defmethod events/on-double-click :link [vk object ^js e]
  ;; Original: reh.
  (let [db @flow/app-db]
    (if (and (link/web-link? object) (not= 2 (.-button e)) (not (editing? db vk object)))
      (do (link/open! object) (.preventDefault e))
      ((get-method events/on-double-click :default) vk object e))))

;; The play button, drawn on the card's picture when it has a video (while that plays the frame covers it).
(defmethod draw/draw-object :link [ctx object rect deps flags scale on-load]
  (let [drawn ((get-method draw/draw-object :default) ctx object rect deps flags scale on-load)]
    (when (and drawn (link/playable? object))
      (canvas/draw! ctx (play/gfx object) :on-load on-load :color-mapping (:color-mapping flags)))
    drawn))
