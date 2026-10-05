(ns board.resize.views
  "Dragging a selection handle to resize. Original: board.resize.views
  (SNf, resize-move PNf; main.js:238347-238366)."
  (:require [board.canvas.pointer.views :as pointer]
            [board.guides.state.toggle]
            [board.resize.state :as state]
            [board.selection.state]
            [board.selection.views.multiselect :as multiselect]
            [board.viewport.auto-pan.views :as auto-pan]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(defn resize-move
  "Original: PNf."
  [db vk {:keys [page-xy shift? alt?]}]
  (state/resize-to db vk (flow/sub db ::viewport/window->board-pos vk page-xy)
                   :snap? (not (flow/sub db :board.guides.state.toggle/no-snap?))
                   :lock-aspect? shift? :symmetric? alt?))

(flow/reg-event ::resize-move resize-move)

(defn resize-modifier
  "Shift or alt pressed or released during a resize resizes again from the
  last position with just that modifier (unsnapped). Original: SNf's :key
  handler (a$e without :pos)."
  [db vk {:keys [key down?]}]
  (case key
    :shift (state/resize-to db vk nil :lock-aspect? down?)
    :alt (state/resize-to db vk nil :symmetric? down?)
    db))

(flow/reg-event ::resize-modifier resize-modifier)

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
                       :key (fn [_ arg] (flow/dispatch ::resize-modifier vk arg :quiet))
                       :finish (fn [_ _] (flow/dispatch ::state/resize-finish vk))
                       :cancel (fn [_ _] (flow/dispatch ::state/resize-cancel vk))})]
      (when registered
        (flow/dispatch ::auto-pan/start vk)
        (flow/dispatch ::state/resize-start
                       {:viewport-key vk :horiz horiz :vert vert :sel-rect sel-rect
                        :start-pos (flow/sub db ::viewport/window->board-pos vk page-xy)
                        :objects (vec (flow/sub db :board.selection.state/selected-objects vk))})))))
