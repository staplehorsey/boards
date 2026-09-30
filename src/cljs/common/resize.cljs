(ns common.resize
  "Calls :on-resize when its single hiccup child's element changes size
  (original: $W.KP)."
  (:require [reagent.core :as r]))

(defn- chain-ref
  "A ref callback that sets the child's own ref (fn or atom) and then calls `f`."
  [own f]
  (fn [el]
    (cond (fn? own) (own el) (satisfies? IReset own) (reset! own el))
    (f el)))

(defn observer [{:keys [on-resize]} child]
  (r/with-let [observer (js/ResizeObserver. on-resize)]
    (let [[tag attrs & children] (if (map? (second child)) child (into [(first child) {}] (rest child)))]
      (into [tag (update attrs :ref chain-ref (fn [el] (if el (.observe observer el) (.disconnect observer))))]
            children))
    (finally (.disconnect observer))))
