(ns board.canvas.facets.objects
  "Draws every object of the board as a sprite, redrawing an object when it
  (or the color mode) changes. Original: lYh/fYh/jYh and $W.bYh
  (main.js:341368-341480)."
  (:require [board.canvas.draw :as draw]
            [board.voting.session]
            [board.frame.model :as frame]
            [board.group.state :as group]
            [board.canvas.facet :as facet]
            [board.canvas.facets.present]
            [board.plan.stack.panel-state]
            [board.plan.stack.state]
            [board.frame.state]
            [board.object.state.moving]
            [board.history.state :as history]
            [board.present.api]
            [board.present.primary.state]
            [board.present.state]
            [board.object.model.move :as move-model]
            [board.object.state.transient :as transient]
            [color-mode.state :as color-mode]
            [board.input.state]
            [items.state :as items]
            [theme.model.token :as token]
            [theme.state]
            [reagent.core :as r]
            [reagent.ratom :as ratom]
            [red.color]
            [board.viewport.state]
            [board.hover.state :as hover]
            [board.state.access]
            [clojure.string :as str]
            [geom.rect :as rect]
            [uni.flow :refer [<sub]]))

(defn- translate [rect {:keys [x y]}] (assoc rect :x (+ (:x rect) x) :y (+ (:y rect) y)))

(defn- painting*
  "Runs `f` outside any reactive context. The canvas may paint a sprite
  right when it is added, inside the tracker that adds it; whatever the paint
  reads (an avatar from the app db, say) must not become a dependency of
  that tracker, or every change of the db redraws every object."
  [f]
  (binding [ratom/*ratom-context* nil] (f)))

(defn remove-object-sprite! [^js sprite-layer object]
  (let [id (str (:item-id object))]
    (.removeSprite sprite-layer id)
    ;; Original (QXh) only for types that support overlays; the port's
    ;; default overlay (any :overlay-gfx) is removed too.
    (when (or (draw/support-object-overlay? object) (some? (draw/overlay-gfx object)))
      (.removeSprite sprite-layer (str id "-o")))))

(defn- children-clip-shape
  "The shape (relative to the sprite's rect) an object clips its children to:
  a frame's clip rect, and an iPhone 14's rounded screen. Original: RXh
  (board.group.model/children-clip-rect and -path for frames)."
  [object sprite-rect]
  (when (= :frame (draw/object-type object))
    (when-let [{:keys [x y width height]} (frame/clip-rect object)]
      (let [rect #js {:x (- x (:x sprite-rect)) :y (- y (:y sprite-rect)) :width width :height height}]
        (if-let [d (frame/children-clip-path object sprite-rect)]
          #js [rect d]
          rect)))))

(defn- sprite-rect
  "Where an object's sprite is, in board coordinates."
  [object rect]
  (if (draw/rgfx object) (translate rect (draw/object-rect object)) rect))

(defn- move-object-sprite!
  "Moves the sprite(s) of `object` to where it is `delta` away, without
  drawing it again. This is a fast move's job (many objects moving: the
  sprites only move, f5c's :movements). Original: moveSpriteTo."
  [^js sprite-layer object delta]
  (when-let [rect (draw/draw-rect object)]
    (let [{:keys [x y]} (translate (sprite-rect object rect) delta)
          id (str (:item-id object))]
      (.moveSpriteTo sprite-layer id #js {:x x :y y})
      (.moveSpriteTo sprite-layer (str id "-o") #js {:x x :y y}))))

(defn draw-object-sprite!
  "Adds or replaces the sprite(s) of `object`. Original: $W.bYh."
  [^js sprite-layer object {:keys [deps dirty-tracker animate render-flags hidden movement-delta]}]
  (if-let [rect (draw/draw-rect object)]
    (let [id (str (:item-id object))
          sprite-rect (cond-> (sprite-rect object rect)
                        movement-delta (translate movement-delta))
          redraw! (if dirty-tracker #(swap! dirty-tracker inc) identity)
          flags (assoc render-flags :skip-canvas-resize? true)
          parent (some-> (draw/parent-object-id object) str)
          overlay? (draw/draw-object-overlay? object deps)]
      (.addOrReplaceSprite sprite-layer
                           #js {:id id
                                :rect (clj->js sprite-rect)
                                :zIndex (clj->js (draw/order object))
                                :childrenClipShape (children-clip-shape object sprite-rect)
                                :ignoreParentClip (group/exempt-from-parent-clip? object)
                                :parentId parent
                                :hidden (boolean hidden)
                                :animate (clj->js animate)
                                :draw (fn [ctx] (painting* #(draw/draw-object ctx object rect deps flags 1 redraw!)))})
      ;; The overlay sprite: above the object, below its children.
      (if overlay?
        (.addOrReplaceSprite sprite-layer
                             #js {:id (str id "-o")
                                  :rect (clj->js sprite-rect)
                                  :zIndex (clj->js (conj (vec (draw/order object)) -2147483648))
                                  :parentId parent
                                  :ignoreParentClip (group/exempt-from-parent-clip? object)
                                  :hidden (boolean hidden)
                                  :animate (clj->js animate)
                                  :draw (fn [ctx] (painting* #(draw/draw-object-overlay ctx object rect deps flags 1 redraw!)))})
        (.removeSprite sprite-layer (str id "-o"))))
    (remove-object-sprite! sprite-layer object)))

(defn- group? [object] (= :group (draw/object-type object)))

(defn label-alpha
  "Frame labels fade out as the board is zoomed out past 8. Original: CXh."
  [zoom]
  (if (<= zoom 8) 1 (- 1 (/ (- zoom 8) 2))))

;; Original: ERc, the control point offset of a rounded corner.
(def ^:private corner-k (- 1 0.551784))

(defn- grip-rounded-rect!
  "Adds a rounded rect to the path. Original: FRc."
  [^js ctx x y w h r]
  (let [right (+ x w) bottom (+ y h) q (* r corner-k)]
    (.moveTo ctx (+ x r) y)
    (.lineTo ctx (- right r) y)
    (.bezierCurveTo ctx (- right q) y right (+ y q) right (+ y r))
    (.lineTo ctx right (- bottom r))
    (.bezierCurveTo ctx right (- bottom q) (- right q) bottom (- right r) bottom)
    (.lineTo ctx (+ x r) bottom)
    (.bezierCurveTo ctx (+ x q) bottom x (- bottom q) x (- bottom r))
    (.lineTo ctx x (+ y r))
    (.bezierCurveTo ctx x (+ y q) (+ x q) y (+ x r) y)))

(defn- draw-grip!
  "Six dots (3 by 2) in the label's corner. Original: dAh."
  [highlight? ^js ctx]
  (set! (.-fillStyle ctx) (if highlight? "oklch(67% 0.184343 301)" "oklch(74% 0.024853 248)"))
  (doseq [b (range 3) c (range 2)]
    (grip-rounded-rect! ctx (* b 5) (+ (* c 5) 4) 3 3 0.75))
  (.fill ctx))

(defn- sync-frame-label!
  "A frame's name drawn above it, at a fixed size whatever the zoom; not
  while it is being edited. A frame outlined (hovered, or from the present
  panel) has a purple label; the slide being presented has none, and a
  presenting embed shows no section labels. Labels fade out when zoomed far
  out. A hovered frame without a name shows a grip in place of the name
  (dAh). Original: KXh / HXh."
  [^js label-layer object theme {:keys [editing? highlight? current-slide? hide-section-label? zoom grip?]}]
  (let [id (str (:item-id object))
        {:keys [x y width]} (get-in object [:data :rect])
        alpha (label-alpha (or zoom 1))
        text (or (get-in object [:data :text]) "")
        grip? (and grip? (not current-slide?) (not= alpha 0) (str/blank? text))
        color (cond current-slide? "transparent"
                    highlight? "oklch(67% 0.184343 301)"
                    :else (token/token->csscol :bg :silver theme :light))]
    (if (or (draw/deleted? object) editing? hide-section-label? (nil? x))
      (.removeScalingLabel label-layer id)
      (.addOrReplaceScalingLabel label-layer
                                 #js {:id id :anchor #js {:x x :y y} :width width :staticHeight (if grip? 16 14)
                                      :font "normal normal 13px Dinsical, system-ui, sans-serif"
                                      :color (if (and (< alpha 1) (not current-slide?))
                                               (red.color/with-alpha color (max 0 alpha))
                                               color)
                                      :draw (when grip? (partial draw-grip! highlight?))
                                      :text text}))))

(defn- grip-visible?
  "Whether the pointer is near the frame (its rect with the top at the
  label's, outset by 5), to show the grip. Original: Lmf."
  [vk id object]
  (let [pos (<sub :board.hover.state/pointer-pos-when-hover vk id)
        r (get-in object [:data :rect])]
    (boolean
     (and pos (<sub :board.state.access/readwrite? vk) (rect/rect? r)
          (rect/rect? (get-in object [:data :text-rect]))
          (let [label (hover/frame-label-rect object (<sub :board.viewport.state/zoom vk))]
            (rect/contains-point? (rect/outset (assoc r :y (:y label) :height (- (rect/bottom r) (:y label)))
                                               {:left 5 :top 5 :right 5 :bottom 5})
                                  pos))))))

(defn- track-frame-label!
  "Keeps a frame's label current, apart from its sprite, as it also follows
  the zoom and the pointer. Original: KXh (\"<id>-fl\")."
  [f instance id]
  (let [vk (facet/viewport-key instance)
        file-id (:file-id vk)]
    (facet/track! f (str id "-fl")
                  (fn []
                    (when-let [object (<sub ::transient/object file-id id)]
                      (sync-frame-label! (:frame-label-layer instance) object (<sub :theme.state/theme file-id)
                                         {:editing? (<sub :board.input.state/is-input-object-id? id vk)
                                          :highlight? (or (<sub :board.frame.state/frame-hover-outline-visible? vk id)
                                                          (<sub :board.present.primary.state/highlighted-view-id? id))
                                          :current-slide? (<sub :board.present.state/current-slide-id? vk id)
                                          :hide-section-label? (and (:embed? vk)
                                                                    (<sub :board.present.api/presenting? vk)
                                                                    (some? (get-in object [:data :section])))
                                          :zoom (<sub :board.viewport.state/zoom vk)
                                          :grip? (grip-visible? vk id object)}))))))

(defn- translation
  "How far `object` is from `before`, when it is the very same object moved
  (translate-object gives it from `before`), else nil."
  [before object]
  (when (and before (not= before object))
    (let [a (get-in before [:data :rect]) b (get-in object [:data :rect])]
      (when (and (map? a) (map? b))
        (let [d {:x (- (:x b) (:x a)) :y (- (:y b) (:y a))}]
          (when (and (not (and (zero? (:x d)) (zero? (:y d))))
                     (= object (move-model/translate-object before d)))
            d))))))

(defn- draw-or-move!
  "Draws `object`'s sprite, or, when it is only the object last drawn moved
  (a few objects dragged), moves the sprite, which is much less work than
  recording it again. `last-draw` remembers what was drawn."
  [sprite-layer object last-draw opts]
  (let [shared (dissoc opts :dirty-tracker)
        prev @last-draw]
    (if (and (translation (:object prev) object) (= shared (:opts prev)))
      (move-object-sprite! sprite-layer object {:x 0 :y 0})
      (draw-object-sprite! sprite-layer object opts))
    (vreset! last-draw {:object object :opts shared})))

(defn- track-object!
  "Keeps object `id`'s sprite current. Calls `on-first-render` after the first pass."
  [f instance id on-first-render]
  (let [vk (facet/viewport-key instance)
        file-id (:file-id vk)
        ^js sprite-layer (:sprite-layer instance)
        dirty (r/atom 0)
        last-draw (volatile! nil)
        first? (atom true)]
    (facet/track! f id
                  (fn []
                    @dirty
                    (let [first-run? @first?
                          ;; In history mode the board shows the selected change's
                          ;; objects in place of its own (hide-in-history-mode, CYh/yYh).
                          pane-id (:pane-id vk)
                          snapshot? (<sub ::history/hide-live-objects? pane-id)
                          object (if snapshot?
                                   (get (<sub ::history/selected-snapshot pane-id) id)
                                   ;; (Its own value: set only when this object changes.)
                                   @(transient/object-ref file-id id))
                          _mode (<sub ::color-mode/effective-color-mode)]
                      (when (and first-run? object (= :frame (draw/object-type object)) (:frame-label-layer instance))
                        (track-frame-label! f instance id))
                      (when first-run? (reset! first? false))
                      ;; Gone: not in the selected change, or out of the render copy (a
                      ;; deletion from the server takes it out, board.state.sync). What was
                      ;; drawn last is forgotten too, so a later copy draws in full rather
                      ;; than moving a sprite that is no longer there.
                      (when (nil? object)
                        (vreset! last-draw nil)
                        (.removeSprite sprite-layer (str id))
                        (.removeSprite sprite-layer (str id "-o")))
                      (when object
                        (if-let [delta (<sub :board.object.state.moving/movement-delta id)]
                          ;; A fast move: the sprite only moves.
                          (move-object-sprite! sprite-layer object delta)
                        ;; (Frame labels have their own track, KXh.)
                        ;; The original binds the object's theme ($W.ZI) while drawing; here the theme
                        ;; travels in the render and draw deps instead.
                        (let [deps (when-not (draw/deleted? object) (assoc (draw/object-deps vk object :unicanvas? true) :viewport-key vk))]
                          (if (or (draw/deleted? object) (not (or (draw/draw-object? object) (group? object))))
                            (do (vreset! last-draw nil)
                                (remove-object-sprite! sprite-layer object))
                            ;; The object being edited draws without its text.
                            ;; Objects a presentation leaves out are hidden.
                            ;; Objects whose group's children are hidden elsewhere are hidden
                            ;; (yEc); a fast move moves the sprites by a delta.
                            ;; The original's focused render while editing (mJ with :focused? true)
                            ;; adds placeholder content to empty blocks; the DOM editor draws
                            ;; those here (board.editor.views, --placeholder-content).
                            (draw-or-move! sprite-layer object last-draw
                                                 {:deps (assoc deps
                                                               ;; The stack whose panel is open (its cards hide).
                                                               :stack-panel-open? (let [open (<sub :board.plan.stack.panel-state/open-stack-id)]
                                                                                    (and open (= open (:item-id object))))
                                                               ;; Where the pointer is over a stack, for its buttons' hover look.
                                                               :stack-pointer (when (= :stack (get-in object [:data :object-type]))
                                                                                (<sub :board.hover.state/pointer-pos-when-hover vk id))
                                                               ;; The slot a card being dragged would take in a stack.
                                                               :stack-slot (when (= :stack (get-in object [:data :object-type]))
                                                                             (<sub :board.plan.stack.state/hover-slot vk id))
                                                               :input? (<sub :board.input.state/is-input-object-id? id vk)
                                                               ;; The votes on a note or card (board.voting.gfx).
                                                               :vote-bubble (when (#{:simple-note :task :note} (get-in object [:data :object-type]))
                                                                              (<sub :board.voting.session/sprite-bubble vk id))
                                                               :draw-editor-canvas-content?
                                                               (<sub :board.input.state/draw-editor-canvas-content? id vk))
                                                  :dirty-tracker dirty
                                                  :render-flags {}
                                                  :hidden (or (<sub :board.canvas.facets.present/hide-object-id? vk id)
                                                              (<sub :board.group.state/hidden-object? object))})))))
                      (when (and first-run? on-first-render) (on-first-render)))))))

(defn- render-all!
  "The first render: each object on its own tick, then predraw and on-ready. Original: jYh."
  [ids f instance on-ready]
  (-> (js/Promise.all
       (clj->js (map (fn [id] (js/Promise. (fn [resolve] (js/setTimeout #(track-object! f instance id resolve)))))
                     ids)))
      (.then (fn [] (.then (.predraw ^js (facet/uc instance)) #(when on-ready (on-ready)))))))

(defn- sync-ghosts!
  "With the current state shown beside a past one, the objects that differ
  from the snapshot draw faintly where they are now. Original: vYh's
  current-state layer (the :history ghosts)."
  [instance drawn]
  (let [vk (facet/viewport-key instance)
        pane-id (:pane-id vk)
        ^js layer (:sprite-layer instance)
        snapshot (when (<sub ::history/hide-live-objects? pane-id) (<sub ::history/selected-snapshot pane-id))
        live (when (and snapshot (<sub ::history/show-current-state? pane-id)) (<sub ::history/current-objects pane-id))
        ghosts (into {} (filter (fn [[id o]] (and (not (:deleted o)) (not= o (get snapshot id))))) live)
        ids (into #{} (map (fn [[id _]] (str id "-g"))) ghosts)]
    (doseq [id (remove ids @drawn)] (.removeSprite layer id))
    (reset! drawn ids)
    (doseq [[id object] ghosts
            :let [rect (draw/draw-rect object)]
            :when rect]
      (let [sprite-rect (if (draw/rgfx object) (translate rect (draw/object-rect object)) rect)
            deps (assoc (draw/object-deps vk object :unicanvas? true) :viewport-key vk)]
        (.addOrReplaceSprite layer
                             #js {:id (str id "-g")
                                  :rect (clj->js sprite-rect)
                                  :zIndex (clj->js (into [-2147483647] (draw/order object)))
                                  :ignoreParentClip true
                                  :draw (fn [^js ctx]
                                          (set! (.-globalAlpha ctx) 0.3)
                                          (draw/draw-object ctx object rect deps {:skip-canvas-resize? true} 1 identity))})))))

(defn add
  "Original: lYh."
  [instance on-ready]
  (let [file-id (:file-id (facet/viewport-key instance))
        f (facet/facet :objects)
        first? (atom true)]
    (facet/track! f :item-ids
                  (fn []
                    (let [pane-id (:pane-id (facet/viewport-key instance))
                          ids (cond-> (vec (<sub ::items/parent-children-ids file-id))
                                ;; Objects the board no longer has, as the selected change shows them.
                                (<sub ::history/hide-live-objects? pane-id)
                                (into (keys (<sub ::history/selected-snapshot pane-id))))
                          tracked (:track @(:state- f))]
                      (if @first?
                        (do (reset! first? false) (render-all! ids f instance on-ready))
                        (doseq [id ids :when (not (contains? tracked id))]
                          (track-object! f instance id nil))))))
    (let [drawn (atom #{})]
      (facet/track! f :history-ghosts (fn [] (sync-ghosts! instance drawn))))
    (facet/add-facet instance f)))
