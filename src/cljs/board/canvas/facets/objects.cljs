(ns board.canvas.facets.objects
  "Draws every object of the board as a sprite, redrawing an object when it
  (or the color mode) changes. Original: lYh/fYh/jYh and $W.bYh
  (main.js:341368-341480)."
  (:require [board.canvas.draw :as draw]
            [board.canvas.facet :as facet]
            [board.object.state.transient :as transient]
            [color-mode.state :as color-mode]
            [board.input.state]
            [items.state :as items]
            [theme.model.token :as token]
            [theme.state]
            [reagent.core :as r]
            [uni.flow :refer [<sub]]))

(defn- translate [rect {:keys [x y]}] (assoc rect :x (+ (:x rect) x) :y (+ (:y rect) y)))

(defn remove-object-sprite! [^js sprite-layer object]
  (let [id (str (:item-id object))]
    (.removeSprite sprite-layer id)
    (when (draw/support-object-overlay? object)
      (.removeSprite sprite-layer (str id "-o")))))

(defn draw-object-sprite!
  "Adds or replaces the sprite(s) of `object`. Original: $W.bYh."
  [^js sprite-layer object {:keys [deps dirty-tracker animate render-flags hidden movement-delta]}]
  (if-let [rect (draw/draw-rect object)]
    (let [id (str (:item-id object))
          sprite-rect (cond-> (if (draw/rgfx object) (translate rect (draw/object-rect object)) rect)
                        movement-delta (translate movement-delta))
          redraw! (if dirty-tracker #(swap! dirty-tracker inc) identity)
          flags (assoc render-flags :skip-canvas-resize? true)
          parent (some-> (draw/parent-object-id object) str)
          overlay? (draw/draw-object-overlay? object deps)]
      (.addOrReplaceSprite sprite-layer
                           #js {:id id
                                :rect (clj->js sprite-rect)
                                :zIndex (clj->js (draw/order object))
                                ;; TODO(port): clip shapes for children (RXh) and
                                ;; board.group.model/exempt-from-parent-clip?.
                                :childrenClipShape nil
                                :ignoreParentClip false
                                :parentId parent
                                :hidden (boolean hidden)
                                :animate (clj->js animate)
                                :draw (fn [ctx] (draw/draw-object ctx object rect deps flags 1 redraw!))})
      (if overlay?
        (.addOrReplaceSprite sprite-layer
                             #js {:id (str id "-o")
                                  :rect (clj->js sprite-rect)
                                  :zIndex (clj->js (conj (draw/order object) -2147483648))
                                  :parentId parent
                                  :ignoreParentClip false
                                  :draw (fn [ctx] (draw/draw-object-overlay ctx object rect deps flags 1 redraw!))
                                  :hidden (boolean hidden)
                                  :animate (clj->js animate)})
        (.removeSprite sprite-layer (str id "-o"))))
    (remove-object-sprite! sprite-layer object)))

(defn- group? [object] (= :group (draw/object-type object)))

(defn- sync-frame-label!
  "A frame's name drawn above it, at a fixed size whatever the zoom; not
  while it is being edited. Original: KXh / HXh.
  TODO(port): the grip drawn on hover (dAh), highlight and presenting
  states, the label alpha (CXh)."
  [^js label-layer object theme editing?]
  (let [id (str (:item-id object))
        {:keys [x y width]} (get-in object [:data :rect])]
    (if (or (draw/deleted? object) editing? (nil? x))
      (.removeScalingLabel label-layer id)
      (.addOrReplaceScalingLabel label-layer
                                 #js {:id id :anchor #js {:x x :y y} :width width :staticHeight 14
                                      :font "normal normal 13px Dinsical, system-ui, sans-serif"
                                      :color (token/token->csscol :bg :silver theme :light)
                                      :text (or (get-in object [:data :text]) "")}))))

(defn- track-object!
  "Keeps object `id`'s sprite current. Calls `on-first-render` after the first pass."
  [f instance id on-first-render]
  (let [vk (facet/viewport-key instance)
        file-id (:file-id vk)
        sprite-layer (:sprite-layer instance)
        dirty (r/atom 0)
        first? (atom true)]
    (facet/track! f id
                  (fn []
                    @dirty
                    (let [first-run? @first?
                          object (<sub ::transient/object file-id id)
                          _mode (<sub ::color-mode/effective-color-mode)]
                      (when (and object (= :frame (draw/object-type object)) (:frame-label-layer instance))
                        (sync-frame-label! (:frame-label-layer instance) object (<sub :theme.state/theme file-id)
                                           (<sub :board.input.state/is-input-object-id? id vk)))
                      (when first-run? (reset! first? false))
                      (when object
                        ;; TODO(port): frame labels for frames (KXh), and the current
                        ;; theme binding ($W.ZI) while drawing.
                        (let [deps (when-not (draw/deleted? object) (assoc (draw/object-deps vk object :unicanvas? true) :viewport-key vk))]
                          (if (or (draw/deleted? object) (not (or (draw/draw-object? object) (group? object))))
                            (remove-object-sprite! sprite-layer object)
                            ;; TODO(port): the input object (being edited) draws without its
                            ;; content; hidden objects (presenting, filters); movement deltas.
                            (draw-object-sprite! sprite-layer object
                                                 {:deps (assoc deps :input? false :draw-editor-canvas-content? true)
                                                  :dirty-tracker dirty
                                                  :render-flags {}
                                                  :hidden false}))))
                      (when (and first-run? on-first-render) (on-first-render)))))))

(defn- render-all!
  "The first render: each object on its own tick, then predraw and on-ready. Original: jYh."
  [ids f instance on-ready]
  (-> (js/Promise.all
       (clj->js (map (fn [id] (js/Promise. (fn [resolve] (js/setTimeout #(track-object! f instance id resolve)))))
                     ids)))
      (.then (fn [] (.then (.predraw ^js (facet/uc instance)) #(when on-ready (on-ready)))))))

(defn add
  "Original: lYh."
  [instance on-ready]
  (let [file-id (:file-id (facet/viewport-key instance))
        f (facet/facet :objects)
        first? (atom true)]
    (facet/track! f :item-ids
                  (fn []
                    (let [ids (<sub ::items/parent-children-ids file-id)
                          tracked (:track @(:state- f))]
                      (if @first?
                        (do (reset! first? false) (render-all! ids f instance on-ready))
                        (doseq [id ids :when (not (contains? tracked id))]
                          (track-object! f instance id nil))))))
    (facet/add-facet instance f)))
