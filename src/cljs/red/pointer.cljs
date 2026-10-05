(ns red.pointer
  "Where the pointer is in the window (nil once it leaves). Original:
  red.pointer (wKc, zKc, BKc, CKc; main.js:212515-212545, 444294-444296)."
  (:require [reagent.core :as r]
            [uni.flow :as flow]))

(defonce pointer-pos (r/atom nil))

(flow/reg-sub ::pointer-pos identity pointer-pos)
(flow/reg-sub ::pointer-in-window? some? pointer-pos)

(defonce ^:private listeners
  (do (.addEventListener js/window "mousemove" (fn [^js e] (reset! pointer-pos {:x (.-clientX e) :y (.-clientY e)})) true)
      (.addEventListener js/document "mouseout"
                         (fn [^js e] (when (nil? (.-relatedTarget e)) (reset! pointer-pos nil))) true)
      true))
