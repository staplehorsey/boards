(ns board.canvas.facet
  "Canvas facets: the pieces of board rendering (grid, objects, labels, …)
  layered onto one Unicanvas renderer. A renderer instance is a map
  {:viewport-key :uc :facets [...] :ready?}; a facet is {:type :state-}, where
  state- holds reagent tracks that push subscription values into the
  renderer as they change."
  (:require ["/red/canvas/index.js" :as unicanvas]
            [reagent.core :as r]
            [reagent.ratom :as ratom]))

(defn create-renderer
  "Promise of a Unicanvas renderer on `canvas`; opts as in DEFAULT_OPTIONS."
  [canvas opts]
  (unicanvas/createRenderer canvas (clj->js opts)))

(defn facet [type]
  {:type type :state- (atom nil)})

(defn viewport-key [instance] (:viewport-key instance))

(defn uc
  "The Unicanvas renderer (JS API from /red/canvas/renderer.js)."
  [instance]
  (:uc instance))

(defn add-facet [instance facet]
  (update instance :facets conj facet))

(defn track!
  "Runs f now and whenever the reactive values it derefs change, until the
  facet is disposed or `untrack!`ed under the same key."
  [facet key f]
  (binding [ratom/*ratom-context* nil]
    (let [t (r/track! f)]
      @t
      (swap! (:state- facet) assoc-in [:track key] t)))
  facet)

(defn untrack! [facet key]
  (when-let [t (get-in @(:state- facet) [:track key])]
    (r/dispose! t)
    (swap! (:state- facet) update :track dissoc key))
  facet)

(defmulti dispose-facet-type! (fn [facet _instance] (:type facet)))
(defmethod dispose-facet-type! :default [_ _] nil)

(defn dispose-facet! [facet instance]
  (dispose-facet-type! facet instance)
  (doseq [[_ t] (:track @(:state- facet))]
    (r/dispose! t)))

;; Live instances by viewport id, for callers outside the canvas component.
(defonce instances (atom {}))

(defn register-instance! [instance]
  (swap! instances assoc (:viewport-id (viewport-key instance)) instance))

(defn unregister-instance! [instance]
  (swap! instances (fn [m]
                     (let [id (:viewport-id (viewport-key instance))]
                       (if (= instance (get m id)) (dissoc m id) m)))))

(defn instance-for [viewport-key]
  (get @instances (:viewport-id viewport-key)))

(defn dispose-instance! [instance]
  (when instance
    (unregister-instance! instance)
    (doseq [f (:facets instance)]
      (dispose-facet! f instance))
    (.dispose ^js (uc instance)))
  nil)

(defn composite-now!
  "Flushes pending reactions, then composites synchronously (e.g. before a
  screenshot)."
  [viewport-key]
  (ratom/flush!)
  (when-let [instance (instance-for viewport-key)]
    (.compositeNow ^js (uc instance))))
