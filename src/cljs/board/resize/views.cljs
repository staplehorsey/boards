(ns board.resize.views
  "Dragging a selection handle to resize. Original: board.resize.views
  (SNf, resize-move PNf; main.js:238347-238366)."
  (:require [board.canvas.pointer.views :as pointer]
            [board.grid.state]
            [board.resize.state :as state]
            [board.selection.state]
            [board.selection.views.multiselect :as multiselect]
            [board.viewport.auto-pan.views :as auto-pan]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(defn resize-move
  "Original: PNf."
  [db vk {:keys [page-xy shift?]}]
  (state/resize-to db vk (flow/sub db ::viewport/window->board-pos vk page-xy)
                   (flow/sub db :board.grid.state/grid-size vk)
                   :lock-aspect? shift?))

(flow/reg-event ::resize-move resize-move)

(defn start-resize!
  "A press on a handle (`horiz`/`vert` of `sel-rect`). Original: SNf."
  [{:keys [viewport-key sel-rect horiz vert]} ^js e]
  (.stopPropagation e)
  (.preventDefault e)
  (when (zero? (.-button e))
    (let [vk viewport-key
          db @flow/app-db
          page-xy {:x (.-pageX e) :y (.-pageY e)}
          registered (pointer/register-operation!
                      vk :resize e
                      {:move (fn [^js e _] (flow/dispatch ::resize-move vk (multiselect/event-info e)))
                       :finish (fn [_ _] (flow/dispatch ::state/resize-finish vk))
                       :cancel (fn [_ _] (flow/dispatch ::state/resize-cancel vk))})]
      (when registered
        (flow/dispatch ::auto-pan/start vk)
        (flow/dispatch ::state/resize-start
                       {:viewport-key vk :horiz horiz :vert vert :sel-rect sel-rect
                        :start-pos (flow/sub db ::viewport/window->board-pos vk page-xy)
                        :objects (vec (flow/sub db :board.selection.state/selected-objects vk))})))))
