(ns parity.probe
  "window.__parity: the observation API the differential harness
  (parity/run.mjs) reads from both builds. Enabled only with ?parity in the URL."
  (:require [board.viewport.main.state]
            [clojure.walk]
            [board.viewport.state]
            [items.state.select]
            [local.library :as library]
            [uni.flow :as flow]))

(defonce ^:private events #js [])
(defonce ^:private ready (atom false))

(defn mark-ready! [] (reset! ready true))

(defn install! []
  (when (.has (js/URLSearchParams. js/location.search) "parity")
    (swap! flow/dispatch-listeners conj
           (fn [id] (.push events (if id (subs (str id) 1) "<anonymous>"))))
    (set! js/window.__parity
          #js {:impl "next"
               :events events
               :take (fn [] (let [taken (.slice events)] (set! (.-length events) 0) taken))
               :ready (fn [] (and @ready (some? (js/document.querySelector "#root > *"))))
               :document (fn [] (clj->js (library/snapshot @flow/app-db 0)))
               :stateKeys (fn [] (clj->js (map str (keys @flow/app-db))))
               :get (fn [path] (pr-str (get-in @flow/app-db (map keyword path))))
               ;; For the port-only scenarios: the objects of the open board, and an event
               ;; dispatched as the app's own code does (what a server's answer would do).
               :objects (fn []
                          (let [db @flow/app-db
                                board (:items.state.select/selected-item-id db)
                                vk (flow/sub db :board.viewport.main.state/selected-file-viewport-key)]
                            (clj->js (for [o (vals (get-in db [:items board :woc :items]))
                                           :when (= :object (:item-type o))
                                           :let [rect (get-in o [:data :rect])]]
                                       {:id (str (:item-id o)) :board (str board)
                                        :type (some-> (get-in o [:data :object-type]) name)
                                        :rect rect
                                        ;; Where it is on the page.
                                        :window (when (and vk rect) (flow/sub db :board.viewport.state/board->window-rect vk rect))}))))
               :dispatch (fn [event & args]
                           (apply flow/dispatch (keyword event)
                                  (map (fn [a] (clojure.walk/postwalk (fn [x] (cond (and (string? x) (re-matches #"[0-9a-f]{8}-[0-9a-f]{4}-.*" x)) (uuid x)
                                                      (and (string? x) (re-matches #":[a-z][a-z0-9?!-]*" x)) (keyword (subs x 1))
                                                      :else x))
                                                     (js->clj a :keywordize-keys true)))
                                       args)))})))
