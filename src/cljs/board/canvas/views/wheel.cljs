(ns board.canvas.views.wheel
  "The mouse wheel and trackpad over the board: scrolling pans, with
  cmd/ctrl (or a pinch, which browsers send as ctrl) it zooms around the
  pointer. How far a step goes depends on the browser and the OS.
  The wheel does nothing while the board's UI is locked, as when presenting
  (DKc). Zooming reverses with the
  user setting :invert-zoom (P3h), which nothing sets yet: the settings
  dialog that lists it (e7i) is not ported.
  Original: board.canvas.views.wheel (z$g, w$g, u$g, B$g, C$g, D$g;
  main.js:317700-317760, 493266-493330)."
  (:require [account.state.user]
            [board.viewport.state :as viewport]
            [red.platform :as platform]
            [uni.flow :as flow]))

(def ^:private os
  (let [p (str (.-platform js/navigator) " " (.-userAgent js/navigator))]
    (cond (re-find #"Win" p) :windows
          (and (re-find #"Linux" p) (not (re-find #"Android" p))) :linux
          :else :osx)))

(def ^:private browser
  (let [ua (.-userAgent js/navigator)]
    (cond (re-find #"Firefox" ua) :firefox
          (and (re-find #"Safari" ua) (not (re-find #"Chrome|Chromium|Edg" ua))) :safari
          :else :chrome)))

(defn zoom-by-wheel
  "Zooms by the wheel's vertical delta times `factor` (by at most half,
  doubled when zooming out) around window point `page-xy`. Original: B$g."
  [db vk {:keys [y]} factor page-xy]
  (let [y (if (flow/sub db :account.state.user/user-data [:settings :invert-zoom]) (- y) y)
        d (max -0.5 (min (* y factor) 0.5))
        d (if (pos? d) (* d 2) d)
        zoom (flow/sub db ::viewport/zoom vk)]
    (viewport/update-zoom db vk (+ zoom (* zoom d)) (flow/sub db ::viewport/window->board-pos vk page-xy))))

(defn- pan-by [db vk {:keys [x y]} k]
  (let [zoom (flow/sub db ::viewport/zoom vk)]
    (viewport/update-offset db vk {:x (* x k zoom) :y (* y k zoom)})))

(defn- swap-axes
  "With shift, a vertical wheel scrolls sideways. Original: C$g."
  [delta shift?]
  (if shift? {:x (:y delta) :y (:x delta)} delta))

(defmulti handle-wheel-platform
  "Original: u$g, by [browser os]."
  (fn [_db browser os _vk _e] [browser os]))

(defmethod handle-wheel-platform :default [db browser os _ _]
  (js/console.error "No mouse wheel adapter for current browser." (pr-str {:browser browser :os os}))
  db)

(defmethod handle-wheel-platform [:chrome :osx] [db _ _ vk {:keys [delta ctrl? defmod? page-xy]}]
  (if (or defmod? ctrl?)
    (zoom-by-wheel db vk delta (if ctrl? 0.008 0.002) page-xy)
    (pan-by db vk delta 1.9)))

(defn- firefox-osx
  "Original: D$g."
  [db vk {:keys [delta delta-mode ctrl? defmod? page-xy]}]
  (let [pixels? (= 0 delta-mode)
        pinch? (and ctrl? pixels?)]
    (if (or defmod? pinch?)
      (zoom-by-wheel db vk delta (cond pinch? 0.008 pixels? 0.002 :else 0.02) page-xy)
      (pan-by db vk delta (if pixels? 1.9 4)))))

(defmethod handle-wheel-platform [:firefox :osx] [db _ _ vk e] (firefox-osx db vk e))

(defmethod handle-wheel-platform [:safari :osx] [db _ _ vk {:keys [delta defmod? page-xy]}]
  (if defmod?
    (zoom-by-wheel db vk delta 0.002 page-xy)
    (pan-by db vk delta 1.9)))

(defmethod handle-wheel-platform [:chrome :windows] [db _ _ vk {:keys [delta ctrl? defmod? shift? page-xy]}]
  (let [wheel? (< 50 (js/Math.abs (:y delta)))
        pinch? (and ctrl? (not wheel?))]
    (if (or defmod? pinch?)
      (zoom-by-wheel db vk delta (cond pinch? 0.008 wheel? 0.0005 :else 0.002) page-xy)
      (pan-by db vk (swap-axes delta shift?) (if wheel? 0.25 1)))))

(def ^:private firefox-windows-scale (/ 150 102))

(defmethod handle-wheel-platform [:firefox :windows] [db _ _ vk {:keys [delta defmod? shift? page-xy]}]
  (let [wheel? (< 50 (js/Math.abs (:y delta)))]
    (if defmod?
      (zoom-by-wheel db vk delta (if wheel? (* 0.0005 firefox-windows-scale) 0.008) page-xy)
      (pan-by db vk (swap-axes delta shift?) (if wheel? (* 0.25 firefox-windows-scale) 1)))))

(defmethod handle-wheel-platform [:chrome :linux] [db _ _ vk e]
  (handle-wheel-platform db :chrome :windows vk e))

(defmethod handle-wheel-platform [:firefox :linux] [db _ _ vk {:keys [delta defmod? shift? page-xy]}]
  (if defmod?
    (zoom-by-wheel db vk delta 0.00006 page-xy)
    (pan-by db vk (swap-axes delta shift?) 0.3)))

(defn handle-wheel'
  "Original: w$g."
  [db vk e]
  (if (flow/sub db ::viewport/lock-board-ui? vk)
    db
    (handle-wheel-platform db browser os vk e)))

(flow/reg-event ::handle-wheel' handle-wheel')

(defn- defmod?
  "Cmd or ctrl, as the board's mouse handlers read it (ONf)."
  [^js e]
  (or (.-metaKey e) (.-ctrlKey e)))

(defn- zoom-key?
  "Original: q$g (on a Mac in Safari or Firefox a pinch is ctrl)."
  [^js e]
  (if (and platform/mac? (not= :chrome browser))
    (or (.-metaKey e) (.-ctrlKey e))
    (if platform/mac? (.-metaKey e) (.-ctrlKey e))))

(defn- can-scroll
  "Which ways the view can still pan within its constraining rect (all
  ways without one). Original: NLc."
  [db vk]
  (let [c (flow/sub db ::viewport/constrain-viewport-rect vk)
        v (flow/sub db ::viewport/visible-canvas-rect vk)
        round #(js/Math.round %)]
    (if (nil? c)
      {:left true :right true :top true :bottom true}
      {:left (< (round (:x c)) (round (:x v)))
       :right (> (round (+ (:x c) (:width c))) (round (+ (:x v) (:width v))))
       :top (< (round (:y c)) (round (:y v)))
       :bottom (> (round (+ (:y c) (:height c))) (round (+ (:y v) (:height v))))})))

(defn on-wheel
  "A wheel event over the board: zooms with cmd/ctrl (Mac: either, as a
  pinch is ctrl), or pans when the view can go that way; otherwise it is
  left to the page. Original: z$g (the :zoom-and-scroll mode)."
  [vk ^js e]
  (let [delta {:x (.-deltaX e) :y (.-deltaY e)}
        info {:page-xy {:x (.-pageX e) :y (.-pageY e)} :shift? (.-shiftKey e) :ctrl? (.-ctrlKey e)
              :alt? (.-altKey e) :defmod? (defmod? e) :delta delta :delta-mode (.-deltaMode e)}
        scroll (can-scroll @flow/app-db vk)]
    (when (or (zoom-key? e)
              (and (neg? (:y delta)) (:top scroll))
              (and (pos? (:y delta)) (:bottom scroll))
              (and (neg? (:x delta)) (:left scroll))
              (and (pos? (:x delta)) (:right scroll)))
      (flow/dispatch ::handle-wheel' vk info)
      (.preventDefault e)
      true)))

(defonce ^:private refs (atom {}))

(defn wheel-ref
  "A ref callback listening (not passively) for wheel events on the
  element, one per viewport so it stays the same across renders."
  [vk]
  (let [k (:viewport-id vk)]
    (or (get-in @refs [k :ref])
        (let [el (atom nil)
              handler (fn [e] (on-wheel vk e))
              ref (fn [node]
                    (when-let [old @el] (.removeEventListener old "wheel" handler))
                    (reset! el node)
                    (when node (.addEventListener node "wheel" handler #js {:passive false})))]
          (swap! refs assoc k {:ref ref})
          ref))))
