(ns board.connector.views.quickadd
  "The quick-add button at the loose end of a selected connector: a press
  adds a copy of the object at the other end there and attaches the end to
  it. Original: rMg with kMg, lMg, mMg (the button's place) and jMg (the
  button and its ghost); A1d with z1d, y1d, l1d (attaching the end);
  main.js:308835-308910, 232485-232624."
  (:require [board.canvas.draw :as draw]
            [board.connector.model :as connector]
            [board.connector.model.dangling :as dangling]
            [board.contextbar.state.frame :as frame]
            [board.movable.views.selection :as sel]
            [board.object.state.upd :as upd]
            [board.quickadd.state :as quickadd]
            [board.selection.state :as selection]
            [board.input.state]
            [board.object.state.add]
            [board.object.state.moving]
            [board.object.state.transient]
            [theme.state]
            [board.state.access]
            [board.undo.state]
            [board.viewport.state]
            [board.toolbar.mode.state]
            [geom.rect :as rect]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn connect-connector
  "Attaches the `endpoint` (:from or :to) of connector `connector-id` to
  object `object-id`, by the side that faces the line. Original: A1d."
  [db {:keys [connector-id object-id endpoint]}]
  (let [find-item (fn [id] (some (fn [[_ items]] (get-in items [:woc :items id])) (:items db)))
        c (find-item connector-id)
        object (find-item object-id)]
    (if-not (and c object)
      db
      (let [rel (dangling/facing-rel c endpoint)
            [id-k rel-k pos-k type-k gone-k] (if (= endpoint :from)
                                               [:from-id :from-rel :from-pos :from-object-type :from-internal?]
                                               [:to-id :to-rel :to-pos :to-object-type :to-internal?])
            c (update c :data #(-> % (assoc id-k object-id rel-k rel
                                            pos-k (connector/end-pos (get-in object [:data :rect]) rel)
                                            type-k (get-in object [:data :object-type]))
                                   (dissoc gone-k)))
            lookup #(get-in db [:items (:parent-id c) :woc :items %])]
        (upd/update-object db (connector/reroute c lookup (flow/sub db :theme.state/theme (:parent-id c)) (connector/items-siblings (get-in db [:items (:parent-id c) :woc :items]))))))))

(flow/reg-event :board.quickadd.state/connect-connector connect-connector)

(defn add-at-end!
  "Adds a copy of the attached object at the free end of connector
  `connector-id`, attaches the end to it, selects it and edits it.
  Original: the button's press in jMg (R0d, C1d, VJ, A1d, gV, fN)."
  [vk connector-id]
  (let [db @flow/app-db
        items (get-in db [:items (:file-id vk) :woc :items])
        connector (items connector-id)
        [end attached-id] (some-> connector dangling/dangling-end)
        attached (items attached-id)]
    (when (and connector attached)
      (let [[tip-pt q] (dangling/tip connector end)
            copy (quickadd/copy-object db attached (dangling/new-object-rect (get-in attached [:data :rect]) tip-pt q))
            id (:item-id copy)]
        (when-let [parent (get-in copy [:data :parent-object-id])]
          (flow/dispatch :board.quickadd.state/try-to-expand-section parent
                         (rect/outset (get-in copy [:data :rect]) {:left 24 :top 24 :right 24 :bottom 24})))
        (flow/dispatch :board.object.state.add/add-object copy :sync-parent? true)
        (flow/dispatch :board.quickadd.state/connect-connector {:connector-id connector-id :object-id id :endpoint end})
        (flow/dispatch :board.viewport.state/scroll-object-into-view vk copy)
        (flow/dispatch :board.selection.state/select-object vk copy)
        (flow/dispatch-sync :board.input.state/set-input-object-id id vk :force? true :first-edit? true)
        (flow/dispatch :board.undo.state/reg-checkpoint)))))

(defn dangling-quickadd
  "The button at the free end of the selected `connector`, in the diagram
  mode. Original: rMg."
  [vk connector]
  (let [hover? (r/atom false)]
    (fn [vk connector]
      (let [id (:item-id connector)
            [end attached-id] (dangling/dangling-end connector)
            attached (when attached-id (<sub :board.object.state.transient/object (:file-id vk) attached-id))
            zoom (<sub :board.viewport.state/zoom vk)]
        (when (and end attached (get-in connector [:data :cont-path])
                   (<sub :board.state.access/readwrite? vk)
                   (<sub :board.quickadd.state/over-zoom-threshold? vk)
                   (frame/supports-connector-quickadd? attached)
                   (= :flowchart (<sub :board.toolbar.mode.state/toolbar-mode-for vk))
                   (<sub ::selection/selected-only-object-id? vk id)
                   (not (<sub :board.object.state.moving/moving-objects?)))
          (let [[tip-pt q] (dangling/tip connector end)
                center (dangling/button-center tip-pt q zoom)
                angle (/ (* 180 (js/Math.atan2 (- (:y center) (:y tip-pt)) (- (:x center) (:x tip-pt)))) js/Math.PI)]
            [:g
             (when @hover?
               (let [ghost (quickadd/copy-object @flow/app-db attached (dangling/new-object-rect (get-in attached [:data :rect]) tip-pt q))]
                 ^{:key "placeholder"} [:g (draw/dom-gfx ghost)]))
             [sel/overlay-button {:viewport-key vk
                                  :center center
                                  :icon :quickadd-first-20
                                  :pos angle
                                  :mini-pos angle
                                  :button-hover?- hover?
                                  :data-wc "quickadd-dangling"
                                  :on-click (fn [^js e]
                                              (.stopPropagation e)
                                              (add-at-end! vk id))}]]))))))
