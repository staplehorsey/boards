(ns local.service-worker
  "Registers the app's service worker (src/html/sw.js) and waits until it
  controls the page, as the reference host does before opening the library
  (src/bootstrap.js).

  Under a sub-path (app.base) the worker lives there too; it asks for the
  whole origin's scope (the library's uploads are /local/assets/<id> there),
  which the host allows with `Service-Worker-Allowed: /` (dist:web's
  _headers), and settles for its own folder otherwise."
  (:require [app.base :as base]))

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
      (-> (if (seq base/path)
            (-> (.register sw (base/prefix "/sw.js") #js {:scope "/"})
                (.catch (fn [e]
                          (js/console.warn "The service worker can't serve /local/assets here (no Service-Worker-Allowed: /)" e)
                          (.register sw (base/prefix "/sw.js") #js {:scope (base/prefix "/")}))))
            (.register sw "/sw.js"))
          (.then (fn [_] (.-ready sw)))
          (.then (fn [_]
                   (when-not (.-controller sw)
                     (js/Promise. (fn [resolve]
                                    (.addEventListener sw "controllerchange" resolve #js {:once true}))))))))))
