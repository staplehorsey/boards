(ns red.content-size
  "The browser viewport size, kept in the db as :viewport-size."
  (:require [red.platform :as platform]
            [uni.flow :as flow]))

(defn viewport-size [db] (:viewport-size db))
(flow/reg-sub ::viewport-size viewport-size)
(flow/reg-sub ::mini? (fn [_] platform/mobile?) [::viewport-size])
(flow/reg-sub ::viewport-width :width [::viewport-size])
(flow/reg-sub ::window-rect
              (fn [size]
                (let [rect (assoc size :x 0 :y 0)]
                  (if platform/desktop-app?
                    ;; Leave room for the desktop window chrome.
                    {:x 6 :y 44 :width (- (:width rect) 12) :height (- (:height rect) 50)}
                    rect)))
              [::viewport-size])

(defn update-viewport-size [db]
  (let [el (if (= "CSS1Compat" (.-compatMode js/document)) (.-documentElement js/document) (.-body js/document))]
    (assoc db :viewport-size {:width (.-clientWidth el) :height (.-clientHeight el)})))

(flow/reg-event ::update-viewport-size update-viewport-size)

(defn watch-viewport-size!
  "Records the viewport size now and on every window resize."
  []
  (flow/dispatch-sync ::update-viewport-size)
  (.addEventListener js/window "resize" #(flow/dispatch ::update-viewport-size :quiet)))
