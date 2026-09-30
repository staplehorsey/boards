(ns common.link
  "An <a> that navigates within the app (original: $W.nQ, main.js:450303).

      [link {:route [:items.routes/->item {:item-slug s}]} \"Open\"]"
  (:require [red.router :as router]
            [reagent.core :as r]
            [uni.flow :as flow]))

(defn- plain-click? [^js e]
  (and (zero? (.-button e)) (not (or (.-metaKey e) (.-ctrlKey e) (.-shiftKey e) (.-altKey e)))))

(defn link [{:keys [target href preload? on-mouse-enter svg? should-route-f route on-click on-mouse-leave] :as props} & children]
  (r/with-let [preload-timer (atom nil)]
    (let [path (if route (router/path route) href)
          click (if route
                  (fn [e]
                    (when (and (if should-route-f (should-route-f e) true)
                               (or (nil? target) (= "_self" target))
                               (plain-click? e))
                      (flow/dispatch ::router/go route)
                      (.preventDefault e))
                    (when on-click (on-click e)))
                  on-click)
          attrs (cond-> (dissoc props :route :preload? :should-route-f :no-warn?)
                  svg? (dissoc :href :svg?)
                  route (assoc :on-mouse-enter (fn [e]
                                                 (when (and (nil? @preload-timer) (not= false preload?))
                                                   (reset! preload-timer (js/setTimeout #(flow/dispatch ::router/preload-route route) 60)))
                                                 (when on-mouse-enter (on-mouse-enter e)))
                               :on-mouse-leave (fn [e]
                                                 (js/clearTimeout @preload-timer)
                                                 (reset! preload-timer nil)
                                                 (when on-mouse-leave (on-mouse-leave e)))))]
      (into [:a (assoc attrs (if svg? :xlink-href :href) (or path "#") :on-click click)] children))))
