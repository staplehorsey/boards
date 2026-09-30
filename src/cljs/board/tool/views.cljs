(ns board.tool.views
  "What the active tool does with presses on the canvas. A method returning
  :default leaves the press to the surface (selection, panning). Original:
  board.tool.views tool-mouse-down/-up/-move/-leave (main.js:469817-469850)."
  (:require [board.tool.state]
            [uni.flow :as flow]))

(defn- tool-type [tool & _] (:type tool))

(defmulti tool-mouse-down "(tool-mouse-down tool vk event) -> :default or nil" tool-type)
(defmethod tool-mouse-down :default [_ _ _] :default)

(defmulti tool-mouse-up "(tool-mouse-up tool vk event)" tool-type)
(defmethod tool-mouse-up :default [_ _ _] nil)

(defmulti tool-mouse-move "(tool-mouse-move db tool vk info) -> db" (fn [_db tool & _] (:type tool)))
(defmethod tool-mouse-move :default [db _ _ _] db)

(defmulti tool-mouse-leave "(tool-mouse-leave db tool vk info) -> db" (fn [_db tool & _] (:type tool)))
(defmethod tool-mouse-leave :default [db _ _ _] db)

(defn active-tool [db] (flow/sub db :board.tool.state/active-tool))
