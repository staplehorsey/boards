(ns common.resize
  "Calls :on-resize when its single hiccup child's element changes size
  (original: $W.KP)."
  (:require [reagent.core :as r]))

(defn- set-ref! [own el]
  (cond (fn? own) (own el) (satisfies? IReset own) (reset! own el))
  nil)

(defn observer
  "The element is observed once, while it is mounted: the ref given to it
  stays the same from render to render. (A new ref each render had React
  detach and attach it, and observing again reports the size again: an
  :on-resize that sets state re-rendered every frame.)"
  [{:keys [on-resize]} child]
  (r/with-let [handler (volatile! on-resize)
               own (volatile! nil)
               node (volatile! nil)
               observer (js/ResizeObserver. (fn [entries o] (when-let [f @handler] (f entries o))))
               ref (fn [el]
                     (vreset! node el)
                     (set-ref! @own el)
                     (if el (.observe observer el) (.disconnect observer))
                     nil)]
    (vreset! handler on-resize)
    (let [[tag attrs & children] (if (map? (second child)) child (into [(first child) {}] (rest child)))
          child-ref (:ref attrs)]
      ;; The child's own ref, when it changes, gets the element as React would give it.
      (when-not (identical? child-ref @own)
        (vreset! own child-ref)
        (when-let [el @node] (set-ref! child-ref el)))
      (into [tag (assoc attrs :ref ref)] children))
    (finally (.disconnect observer))))
