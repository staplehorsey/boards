(ns common.hover
  "Tracks hover, focus and press on a single hiccup child and applies state
  styles/classes to it (original: $W.GP, main.js:221397).

      [hoverable {:hover- my-ratom :hover-class (css …)} [:button …]]

  State atoms can be passed in (:hover-, :focused-, :pressed-) so a parent can
  read them; otherwise the component keeps its own."
  (:require [reagent.core :as r]
            [red.platform :as platform]))

(def ^:private own-keys [:hover- :focused- :pressed- :disabled-style :hover-style :pressed-style
                         :focused-style :hover-class :pressed-class :focused-class])

(defn- split-hiccup [el]
  (let [[tag maybe-attrs & more] el]
    (if (map? maybe-attrs) [tag maybe-attrs more] [tag {} (cons maybe-attrs more)])))

(defn- track-touch
  "On touch devices a touch is followed by emulated mouse events; ignore the
  emulated mouseenter while the touch is in progress."
  [attrs touching]
  (if platform/touch?
    (let [{:keys [on-touch-start on-mouse-up]} attrs]
      (assoc attrs
             :on-touch-start (fn [e] (reset! touching true) (when on-touch-start (on-touch-start e)))
             :on-mouse-up (fn [e] (reset! touching false) (when on-mouse-up (on-mouse-up e)))))
    attrs))

(defn hoverable [props child]
  (r/with-let [own-hover (r/atom false)
               own-focused (r/atom false)
               own-pressed (r/atom false)
               touching (atom false)]
    (let [{:keys [hover- focused- pressed- disabled-style hover-style focused-style pressed-style
                  hover-class focused-class pressed-class]} props
          [tag child-attrs children] (split-hiccup child)
          attrs (merge (apply dissoc props own-keys) child-attrs)
          {:keys [style on-mouse-enter on-mouse-leave on-focus on-blur on-mouse-down on-mouse-up]} attrs
          hover (or hover- own-hover)
          focused (or focused- own-focused)
          pressed (or pressed- own-pressed)
          enabled? (not (:disabled attrs))
          style (cond-> (if (:disabled attrs) (merge style disabled-style) style)
                  (and @hover enabled?) (merge hover-style)
                  (and @focused enabled?) (merge focused-style)
                  (and @pressed enabled?) (merge pressed-style))
          state-class (cond @pressed pressed-class @hover hover-class @focused focused-class)
          attrs (track-touch
                 (assoc attrs
                        :style style
                        :on-mouse-enter (fn [e] (when-not @touching (reset! hover true) (when on-mouse-enter (on-mouse-enter e))))
                        :on-mouse-leave (fn [e] (reset! hover false) (reset! pressed false) (when on-mouse-leave (on-mouse-leave e)))
                        :on-focus (fn [e] (reset! focused true) (when on-focus (on-focus e)))
                        :on-blur (fn [e] (reset! focused false) (when on-blur (on-blur e)))
                        :on-mouse-down (fn [e] (reset! pressed true) (when on-mouse-down (on-mouse-down e)))
                        :on-mouse-up (fn [e] (reset! pressed false) (when on-mouse-up (on-mouse-up e))))
                 touching)
          attrs (if state-class (assoc attrs :class state-class) attrs)]
      (with-meta (into [tag attrs] children) (meta child)))
    (finally
      ;; Unmounting while hovered must not leave shared state atoms stuck on.
      (some-> (:hover- props) (reset! false))
      (some-> (:focused- props) (reset! false))
      (some-> (:pressed- props) (reset! false)))))
