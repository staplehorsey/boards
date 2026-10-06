(ns board.sequence-diagram.compound.tool
  "The tool that places a sequence diagram, and what a new one is. A click
  places a diagram of one participant; dragging out to the right adds a
  participant for each 256px, and down makes it taller. Original: g1h, e1h,
  f1h, the :sequence-diagram methods of board.movable.views.add (K1f),
  board.tool.state (wR), board.toolbar.state (G1) and board.object.model
  (ux, px, qx; main.js:342948-342964, 472026-472036, 503283-503311)."
  (:require [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.resize.state :as resize]
            [board.sequence-diagram.compound]
            [board.sequence-diagram.diagram :as diagram]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :sequence-diagram [k]
  {:key k :type :sequence-diagram :cursor add/crosshair-cursor :icon :obj-sequence-diagram-20
   :no-object-select? true :tooltip "Sequence diagram"})

(defmethod add/new-object-data :sequence-diagram [_ _]
  ;; Original: g1h with e1h: one participant.
  {:object-type :sequence-diagram
   :diagram (diagram/new-diagram (random-uuid))
   :rect {:width 0 :height 0}
   :positions {}
   :v 91})

(defn select-sequence-diagram-tool
  "Makes the sequence diagram tool active. Original: g1h."
  [db & {:as opts}]
  (add/select-placement-tool db :sequence-diagram opts))

(flow/reg-event ::select-sequence-diagram-tool select-sequence-diagram-tool)

(def ^:private min-height 24)

(defn min-size
  "The smallest a diagram goes: tall enough for what it holds. Original: ux."
  [object]
  {:width 24 :height (or (get-in object [:data :positions :content-height]) min-height)})

(defmethod add-views/min-size :sequence-diagram [object] (min-size object))
(defmethod resize/min-size :sequence-diagram [object] (min-size object))

(defmethod add-views/on-add-move :sequence-diagram [object]
  ;; A participant for each 256px the diagram is dragged out beyond the first's 192.
  (let [width (get-in object [:data :rect :width] 0)
        n (max 1 (inc (js/Math.round (/ (- (max width 0) 192) 256))))]
    (diagram/set-participants-count object n random-uuid)))

(defmethod tool-views/tool-mouse-move :sequence-diagram [db _ vk info] (add-views/update-placeholder-pos db vk info))
(defmethod tool-views/tool-mouse-leave :sequence-diagram [db _ _ _] (add-views/preadd-leave-canvas db))
(defmethod tool-views/tool-mouse-down :sequence-diagram [_ vk e] (add-views/start-placement! vk e))
