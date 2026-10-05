(ns local.service-worker
  "Registers the app's service worker (src/html/sw.js) and waits until it
  controls the page, as the reference host does before opening the library
  (src/bootstrap.js).")

(defn install!
  "Promise resolved once /sw.js controls this page. The desktop app serves
  its files from disk and needs no offline cache."
  []
  (let [sw (.-serviceWorker js/navigator)]
    (cond
      (.-boardsDesktop js/window) (js/Promise.resolve nil)
      (not sw)
      (js/Promise.reject (js/Error. "Use a browser with service-worker support on HTTPS or localhost."))
      :else
      (-> (.register sw "/sw.js")
          (.then (fn [_] (.-ready sw)))
          (.then (fn [_]
                   (when-not (.-controller sw)
                     (js/Promise. (fn [resolve]
                                    (.addEventListener sw "controllerchange" resolve #js {:once true}))))))))))
