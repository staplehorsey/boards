(ns board.link.canvas
  "Pointing at a link on the canvas: the hand over its address, a click that
  opens it. Original: the :link methods of j$g, $9g, geh and reh
  (main.js:498417-498433, 330311-330340)."
  (:require [board.canvas.draw :as draw]
            [board.canvas.events :as events]
            [board.input.state]
            [board.link.object :as link]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(defn- editing? [db vk object]
  (flow/sub db :board.input.state/is-input-object-id? (:item-id object) vk))

(defn- on-address?
  "Whether `pos` is over the link's address and the link is not being edited.
  Original: zAh."
  [db vk object pos]
  (boolean (and (link/web-link? object)
                (some-> (get-in object [:data :text-rect]) (rect/contains-point? pos))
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
    (when (and (link/web-link? object)
               (not= 2 (.-button e))
               (or (and (middle-or-modified? e) (rect/contains-point? (get-in object [:data :rect]) pos))
                   (rect/contains-point? (get-in object [:data :text-rect]) pos))
               (not (editing? db vk object)))
      (link/open! object)
      (.preventDefault e))))

(defmethod events/on-double-click :link [vk object ^js e]
  ;; Original: reh.
  (let [db @flow/app-db]
    (if (and (link/web-link? object) (not= 2 (.-button e)) (not (editing? db vk object)))
      (do (link/open! object) (.preventDefault e))
      ((get-method events/on-double-click :default) vk object e))))
