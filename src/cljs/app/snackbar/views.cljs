(ns app.snackbar.views
  "Transient notifications at the bottom of the window."
  (:require [app.snackbar.state :as state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(def layer-id (str (gensym "snackbar-layer")))

;; TODO(port): the snackbar itself (Iie, main.js:235252) once something shows one.
(defn- snackbar [_] nil)

(defn snackbar-layer [{:keys [class style light?]}]
  [:div {:data-wc "snackbar" :id layer-id :class (cx (css :position :absolute) class) :style style}
   (when-let [current (flow/<sub ::state/current-snackbar)]
     ^{:key (:id current)} [snackbar (assoc current :light? light?)])])
