(ns app.context-menu.views
  "The layer that shows the open context menu."
  (:require [app.context-menu.state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(def layer-id (str (gensym "context-menu-layer-")))

;; TODO(port): the menu itself (KEd, main.js:222446) and closing on click (GEd).
(defn- context-menu [_] nil)

(defn context-menu-layer [{:keys [class style]}]
  (let [menu (flow/<sub :app.context-menu.state/menu)]
    [:div {:id layer-id
           :class (cx (css :position :fixed :top 0 :left 0 :width 0 :height 0) class)
           :style style}
     (when menu ^{:key (hash menu)} [context-menu menu])]))
