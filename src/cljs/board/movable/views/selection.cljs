(ns board.movable.views.selection
  "The selection chrome of objects: the outline, resize handles and the
  quick-add buttons. Original: board.movable.views.selection (wMg, xMg, yMg,
  vMg; main.js:308437-308950, 489908-489960) and the handles eOf/tNf/VNf
  (main.js:238120-238400)."
  (:require [board.object.model :refer [object-type]]
            [board.attachment.model :as attachment]
            [board.link.object :as link]
            [board.canvas.draw :as draw]
            [board.input.state]
            [board.mindmap.state]
            [board.object.state.bounds]
            [board.object.state.upd]
            [board.placeholder.state]
            [board.placeholder.views :as placeholder-views]
            [board.connector.state.move-anchor :as move-anchor]
            [board.quickadd.state :as quickadd]
            [board.simple-note.state]
            [board.resize.state]
            [board.resize.views :as resize-views]
            [board.selection.views.multiselect :as multiselect]
            [board.toolbar.mode.state]
            [board.undo.state]
            [board.viewport.state :as viewport]
            [common.icon :as icon]
            [geom.rect :as rect]
            [items.state]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn object-rect [object] (get-in object [:data :rect]))

(defn selection-rect-props
  "Original: qLg."
  []
  {:fill :none
   :class (css :stroke (v :selection-rect))
   :stroke-width 1.5
   :vector-effect :non-scaling-stroke
   :stroke-linecap :round
   :stroke-linejoin :round})

(defmulti selection-rect*
  "The outline of a selected object. Original: vMg."
  (fn [object _vk] (object-type object)))

(defmethod selection-rect* :default [object _vk]
  [:rect (merge (object-rect object) (selection-rect-props))])

(defmulti block-hitboxes
  "The parts of a selected object that react to a press on their own, as
  [[id {:rect :on-click}] ...]: a checkbox's box. Original: XQg."
  (fn [object _vk] (object-type object)))
(defmethod block-hitboxes :default [_ _] nil)

(defn- blocky-selection-rect
  "The outline of a selected form component: a stroke in the selection color,
  its blocks' hit areas unless it is being edited. Original: Ybn (dRg, ZQg)."
  [object vk]
  (let [editing? (<sub :board.input.state/is-input-object-id? (:item-id object) vk)
        zoom (<sub ::viewport/zoom vk)
        hitboxes (when-not editing? (block-hitboxes object vk))]
    (cond-> [:g [:rect (merge (object-rect object)
                              {:fill :none :stroke "oklch(67% 0.184343 301)" :stroke-width (* zoom 1.5)
                               :stroke-linecap :round :stroke-linejoin :round
                               :stroke-opacity (if editing? 0.3 1)})]]
      (seq hitboxes)
      (conj (into [:g]
                  (map (fn [[id {:keys [rect on-click]}]]
                         ^{:key (str id)}
                         [:rect (merge rect {:fill-opacity 0 :cursor :pointer
                                             :on-mouse-down (fn [e] (.stopPropagation e))
                                             :on-click (fn [e] (.stopPropagation e) (on-click))})]))
                  hitboxes)))))

(doseq [t [:w-input :w-dropdown :w-group :w-tabs :w-slider]]
  (defmethod selection-rect* t [object vk] [blocky-selection-rect object vk]))

(defmulti extra-handles
  "The handles a selected object has besides its resize handles: a
  tooltip's tip, a slider's value. Original: kli, Fji."
  (fn [object _vk] (object-type object)))
(defmethod extra-handles :default [_ _] nil)

(defn round-handle
  "A round handle at (`x`, `y`) that a press drags, in `data-wc`, drawn at
  the pixel size whatever the zoom. Original: wNf."
  [{:keys [x y zoom data-wc active? on-mouse-down cursor]}]
  [:g {:pointer-events :auto :class "us-0133cae6 us-71f2c6f5 us-830c48f3" :style {:transform (str "scale(" zoom ")")}}
   [:g {:class (str "us-9750bd04 " (if active? "us-89472e2e" "us-61648c9c") " us-1b2cd455")
        :data-wc data-wc :on-mouse-down on-mouse-down :cursor (or cursor "grab")}
    [:circle {:cx x :cy y :r 12}]]
   [:circle {:cx x :cy y :r 4 :stroke-width 1.5 :pointer-events :none
             :class "us-504e8cd5 us-361ddafe us-8b0761e5 us-41b3b48d"}]])

(defmulti interactive?
  "Whether pressing the outline is left to the object. Original: uMg
  (board.object.model/interactive?)."
  object-type)
(defmethod interactive? :default [_] false)

(defn- outline-state
  "What makes the outline fade in again when it changes. Original: sMg."
  [object]
  {:deco (get-in object [:data :style :deco]) :no-fill? (get-in object [:data :style :no-fill?])
   :color (get-in object [:data :style :color]) :state (get-in object [:data :state])})

(defn selection-outline
  "Fades in over 500ms after the object's style changes. Original: wMg."
  [_object _vk]
  (let [last-state (atom nil)
        timer (atom nil)
        opacity (r/atom 1)]
    (fn [object vk]
      (let [state (outline-state object)]
        (when (not= @last-state state)
          (when (some? @last-state)
            (reset! opacity 0)
            (some-> @timer js/clearTimeout)
            (reset! timer (js/setTimeout #(reset! opacity 1) 500)))
          (reset! last-state state))
        [:g {:opacity @opacity
             :class (css :transition "opacity .2s")
             :on-mouse-down (when-not (interactive? object)
                              (fn [e] (multiselect/start-object-move! object vk e)))}
         [selection-rect* object vk]]))))

(defmethod placeholder-views/placeholder-selection-outline* :default [object vk]
  ;; Original: CMg's default, with wMg.
  [selection-outline object vk])

;; ---------------------------------------------------------------------------
;; Resize handles

(defn- point-at
  "Original: kq."
  [r horiz vert]
  {:x (case horiz :left (rect/left r) :right (rect/right r) :center (+ (:x r) (/ (:width r) 2)))
   :y (case vert :top (rect/top r) :bottom (rect/bottom r) :center (+ (:y r) (/ (:height r) 2)))})

(defn- resize-cursor
  "Original: TNf."
  [horiz vert]
  (cond
    (= :center horiz) "ns-resize"
    (= :center vert) "ew-resize"
    (#{[:left :bottom] [:right :top]} [horiz vert]) "nesw-resize"
    :else "nwse-resize"))

(defn- interaction-props
  [{:keys [horiz vert on-double-click] :as props}]
  {:cursor (resize-cursor horiz vert)
   :pointer-events :auto
   :on-mouse-down #(resize-views/start-resize! props %)
   :on-double-click on-double-click})

(defn- edge-handle
  "An invisible strip along an edge. Original: VNf."
  [{:keys [sel-rect hr horiz vert] :as props}]
  (let [{:keys [x y width height]} sel-rect
        [rx rw] (case horiz :left [(- x hr) (* 2 hr)] :right [(- (+ x width) hr) (* 2 hr)] :center [(- x hr) (+ width (* 2 hr))])
        [ry rh] (case vert :top [(- y hr) (* 2 hr)] :bottom [(- (+ y height) hr) (* 2 hr)] :center [(- y hr) (+ height (* 2 hr))])]
    [:rect (merge (interaction-props props) {:x rx :y ry :width rw :height rh :fill "rgba(0,0,0,0)"})]))

(defn- corner-handle
  "A square handle. Original: tNf."
  [_props]
  (let [hover? (r/atom false)]
    (fn [{:keys [zoom pos show-center?] :as props}]
      (let [r (* zoom 4)]
        [:g (merge (interaction-props props)
                   {:on-mouse-over #(reset! hover? true)
                    :on-mouse-out #(reset! hover? false)
                    :vector-effect :non-scaling-stroke})
         [:rect {:x (- (:x pos) r) :y (- (:y pos) r) :width (* 2 r) :height (* 2 r) :rx zoom :ry zoom
                 :vector-effect :non-scaling-stroke :stroke-width 1.5
                 :class (cx (if @hover? (css :stroke (v :handle-hover-bg)) (css :stroke (v :handle-border)))
                            (if @hover? (css :fill (v :handle-hover-bg)) (css :fill (v :handle-bg))))}]
         (when show-center?
           [:circle {:cx (:x pos) :cy (:y pos) :r (* zoom 1.5) :pointer-events :none
                     :class (if @hover? (css :fill (v :handle-bg)) (css :fill (v :handle-border)))}])]))))

(defmulti hidden-handles
  "The sides of a selected object whose resize handles are left out (:top,
  :bottom, :left, :right). Original: hidden-handles (Ebn)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod hidden-handles :default [_] #{})
;; A sequence diagram grows down, not up.
(defmethod hidden-handles :sequence-diagram [_] #{:top})

(defn handles
  "Edge strips and corner handles around `sel-rect`. Original: eOf.
  The size label (XNf) shows while the pointer is over the handles or a
  resize is under way.
  A double click on them sizes a single text, sticky or node to its content
  again; a side in the object's `hidden-handles` has no edge or middle handle."
  [opts]
  (r/with-let [hover? (r/atom false)]
  (let [{:keys [viewport-key sel-rect width? height? no-edges? lock-aspect? offset-handles? objects]} opts
        zoom (<sub ::viewport/zoom viewport-key)
        hr (* zoom 4)
        {:keys [width height]} sel-rect
        both? (and width? height?)
        edges-v? (and height? (not no-edges?))
        edges-h? (and width? (not no-edges?))
        corners? (and both? (> width (* 2 hr)) (> height (* 2 hr)) (or (> width (* 4 hr)) (> height (* 4 hr))))
        mid-v? (and height? (or no-edges? (not both?)) (not lock-aspect?) (> height (* 2 hr)))
        mid-h? (and width? (or no-edges? (not both?)) (not lock-aspect?) (or (> width (* 2 hr)) offset-handles?))
        single (when (= 1 (count objects)) (first objects))
        hidden (if single (hidden-handles single) #{})
        ;; Original: da.
        on-double-click (when (and single (board.resize.state/can-autosize? single)
                                   (not (get-in single [:data :autosize])))
                          (fn [e]
                            (let [db @flow/app-db
                                  ctx (board.placeholder.state/render-context db (:parent-id single))]
                              (flow/dispatch :board.object.state.upd/update-object-f (:item-id single)
                                             board.resize.state/autosize ctx)
                              (flow/dispatch :board.undo.state/reg-checkpoint :operation :undo/set-autosize))
                            (.stopPropagation e)))
        props (fn [horiz vert] {:sel-rect sel-rect :zoom zoom :hr hr :horiz horiz :vert vert
                                :pos (point-at sel-rect horiz vert) :viewport-key viewport-key
                                :on-double-click on-double-click})]
    [:g {:on-mouse-enter #(reset! hover? true) :on-mouse-leave #(reset! hover? false)}
     (when edges-v? [:<> (when-not (hidden :top) [edge-handle (props :center :top)])
                     (when-not (hidden :bottom) [edge-handle (props :center :bottom)])])
     (when edges-h? [:<> (when-not (hidden :left) [edge-handle (props :left :center)])
                     (when-not (hidden :right) [edge-handle (props :right :center)])])
     (when corners?
       [:<> (when-not (hidden :top) [corner-handle (props :left :top)]) (when-not (hidden :top) [corner-handle (props :right :top)])
        [corner-handle (props :right :bottom)] [corner-handle (props :left :bottom)]])
     (when mid-v? [:<> (when-not (hidden :top) [corner-handle (props :center :top)])
                   (when-not (hidden :bottom) [corner-handle (props :center :bottom)])])
     (when mid-h?
       [:<> [corner-handle (cond-> (props :left :center) offset-handles? (update-in [:pos :x] - hr))]
        [corner-handle (cond-> (props :right :center) offset-handles? (update-in [:pos :x] + hr))]])
     (when (or @hover? (<sub :board.resize.state/resizing? viewport-key))
       [placeholder-views/size-info {:viewport-key viewport-key :rect sel-rect :objects objects}])])))

(defmulti resizable-width?
  "Original: px (board.object.model).
  A link resizes only as a card, with a picture or as a video (XEc)."
  object-type)
(defmethod resizable-width? :default [_] false)
(defmethod resizable-width? :link [o] (link/resizable? o))
(doseq [t [:image :attachment :group :text :icon :w-annotation :w-icon :stack :simple-note :shape :w-group
           :w-shape :w-tooltip :freehand :code :sd-actor :w-dropdown :w-divider :w-button :w-cross :w-lorem
           :w-overlay :w-pattern :w-input]]
  (defmethod resizable-width? t [_] true))
;; Plain and window frames resize; device frames keep the device's width.
(defmethod resizable-width? :frame [o] (contains? #{:desktop :plain} (get-in o [:data :frame-type])))
(defmethod resizable-width? :fresh-table [o] (not (get-in o [:data :adding?])))
(defmethod resizable-width? :w-tabs [o] (= :horizontal (get-in o [:data :direction] :vertical)))
(defmethod resizable-width? :task [o] (not= :stack (get-in o [:data :group-type])))
(defmethod resizable-width? :w-slider [o] (not= :stars (get-in o [:data :slider-type])))

(defmulti resizable-height?
  "Original: qx (board.object.model).
  Links as for width; attachments only when they show an image or video (xF)."
  object-type)
(defmethod resizable-height? :default [_] false)
(defmethod resizable-height? :link [o] (link/resizable? o))
(doseq [t [:frame :image :group :icon :w-icon :stack :simple-note :shape :w-shape :freehand
           :sequence-diagram :w-divider :w-cross :w-lorem :w-overlay :w-pattern]]
  (defmethod resizable-height? t [_] true))
;; Only attachments showing an image or video (xF).
(defmethod resizable-height? :attachment [o] (boolean (attachment/media? o)))
(defmethod resizable-height? :fresh-table [o] (not (get-in o [:data :adding?])))
(defmethod resizable-height? :w-input [o] (boolean (get-in o [:data :multiline])))

(defmulti offset-handles?
  "Whether the resize handles sit outside the object, which has little room
  at its sides. Original: ybn (board.object.model)."
  object-type)
(defmethod offset-handles? :default [_] false)
(doseq [t [:w-annotation :w-group :w-tabs :w-slider :w-lorem :code]]
  (defmethod offset-handles? t [_] true))
(defmethod offset-handles? :w-button [o] (= :underline (get-in o [:data :style :deco])))

(defmulti lock-aspect?
  "Original: k7b."
  object-type)
(defmethod lock-aspect? :default [_] false)
(defmethod lock-aspect? :link [o] (link/resizable? o))

(defn object-handles
  "Original: xMg."
  [object vk & {:keys [no-edges?]}]
  [handles {:sel-rect (object-rect object)
            :height? (resizable-height? object)
            :width? (resizable-width? object)
            :objects [object]
            :viewport-key vk
            :lock-aspect? (lock-aspect? object)
            :offset-handles? (offset-handles? object)
            :no-edges? no-edges?}])

;; ---------------------------------------------------------------------------
;; Quick add

(defn- rotation
  "Original: TLg."
  [pos]
  (if (number? pos) pos (case pos :up -90 :right 0 :down 90 :left 180 nil)))

(defn- half-disc-path
  "Original: ULg."
  [{:keys [x y]} r]
  (str "M" x " " (- y r) "A" r " " r " 0 0 1 " x " " (+ y r) "L" x " " (- y r) "Z"))

(defn- hit-path
  "Original: VLg."
  [{:keys [x y] :as c} r w]
  (str (half-disc-path c r) "M" (- x w) " " (- y r) "L" (+ x w) " " (- y r) "L" (+ x w) " " (+ y r) "L" (- x w) " " (+ y r) "Z"))

(defn- button-icon
  "Original: SLg."
  [{:keys [center zoom pos transform icon]}]
  (let [size (* zoom 20)
        t (or transform
              (if (number? pos)
                (str "rotate(" (- pos 90) " 10 10)")
                (case pos :left "rotate(90 10 10)" :up "rotate(180 10 10)" :right "rotate(270 10 10)" nil)))]
    [:svg {:x (- (:x center) (/ size 2)) :y (- (:y center) (/ size 2)) :width size :height size :view-box "0 0 20 20"}
     [icon/icon {:icon icon :color "var(--us-overlay-button-fg-35b24428)" :transform t}]]))

(defn overlay-button
  "A round button on the canvas overlay that grows on hover. Original: $Lg."
  [{:keys [viewport-key mini-pos transform button-hover?- pos icon on-mouse-down data-wc on-click center]}]
  (let [zoom (<sub ::viewport/zoom viewport-key)
        hover? (when button-hover?- @button-hover?-)
        fill (if hover? "var(--us-overlay-button-hover-bg-0d889599)" "var(--us-overlay-button-bg-230a179a)")
        mini-r (* zoom 4.5)
        angle (rotation mini-pos)
        half? (some? angle)
        rotate (str "rotate(" angle " " (:x center) " " (:y center) ")")]
    [:g {:data-wc data-wc
         :on-mouse-enter #(flow/dispatch-sync ::viewport/set-pointer-over-canvas viewport-key false :quiet)
         :on-mouse-leave #(flow/dispatch-sync ::viewport/set-pointer-over-canvas viewport-key true :quiet)
         :on-mouse-over #(when button-hover?- (reset! button-hover?- true))
         :on-mouse-out #(when button-hover?- (reset! button-hover?- false))
         :on-mouse-down on-mouse-down
         :on-click on-click
         :cursor :pointer}
     (if half?
       [:path {:d (hit-path center (* zoom 24 0.5) (* zoom 4)) :transform rotate :fill "rgba(0,0,0,0)"}]
       [:circle {:cx (:x center) :cy (:y center) :r (* zoom 24 0.5) :fill "rgba(0,0,0,0)"}])
     (when half?
       [:path {:d (half-disc-path center mini-r)
               :transform rotate
               :class (cx (css :pointer-events :none) (if hover? (css :opacity 0) (css :opacity 1))
                          (css :transition "opacity 50ms ease-out"))
               :style {:fill fill}}])
     [:circle {:cx (:x center) :cy (:y center)
               :class (cx (css :pointer-events :none :vector-effect :non-scaling-stroke)
                          (if (and half? (not hover?)) (css :opacity 0) (css :opacity 1))
                          (css :transition "r 50ms ease-out,fill 50ms ease-out,stroke 50ms ease-out,opacity 50ms ease-out"))
               :style {:r (if hover? (* zoom 24 0.5) mini-r) :fill fill}}]
     [:g {:class (cx (css :pointer-events :none) (if hover? (css :opacity 1) (css :opacity 0))
                     (css :transition "opacity 50ms ease-out"))}
      [button-icon {:center center :zoom zoom :pos pos :transform transform :icon icon}]]]))

(defn- edge-center
  "Original: QLg/PLg."
  [r dir]
  (case dir
    :up (point-at r :center :top)
    :right (point-at r :right :center)
    :down (point-at r :center :bottom)
    :left (point-at r :left :center)))

(defn- neighbor-rect
  "`r` moved `dist` past its edge in `dir`. Original: f1d."
  [r dir dist]
  (case dir
    :up (assoc r :y (- (rect/top r) dist (:height r)))
    :down (assoc r :y (+ (rect/bottom r) dist))
    :left (assoc r :x (- (rect/left r) dist (:width r)))
    :right (assoc r :x (+ (rect/right r) dist))))

(defn- add-note-beside!
  "Adds a sticky note beside `object` on the `dir` side, 24 away, in the same
  color, and starts editing it; the section the note is in grows to take
  it. Original: FVg."
  [vk object dir]
  (let [r (neighbor-rect (object-rect object) dir 24)]
    (when-let [parent (get-in object [:data :parent-object-id])]
      (let [[axis size] (if (#{:left :right} dir) [:x :width] [:y :height])]
        (flow/dispatch :board.quickadd.state/try-to-expand-section parent
                       (-> r (update axis - 24) (update size + 48)))))
    (flow/dispatch :board.simple-note.state/add-new-note vk
                   {:autosize (get-in object [:data :autosize]) :rect r
                    :style (select-keys (get-in object [:data :style]) [:color :show-author?])})))

(defn- quickadd-button
  "Original: IVg. A press adds a note beside (FVg); while hovered a copy of
  the note shows where (GVg)."
  [_object _vk _dir]
  (let [hover? (r/atom false)]
    (fn [object vk dir]
      [:g {:on-mouse-out (fn [] nil)}
       (when @hover?
         (let [db @flow/app-db
               copy (quickadd/copy-object db object (neighbor-rect (object-rect object) dir 24))]
           ^{:key "placeholder"} [:g (get-in copy [:data :gfx])]))
       [overlay-button {:viewport-key vk
                        :center (edge-center (object-rect object) dir)
                        :icon :quickadd-plus-20
                        :button-hover?- hover?
                        :pos dir
                        :mini-pos dir
                        :on-mouse-down (fn [^js e]
                                         (add-note-beside! vk object dir)
                                         (.stopPropagation e))}]])))

(defmulti quickadd*
  "Quick-add buttons of a selected object. Original: yMg."
  (fn [object _vk] (object-type object)))

(defmethod quickadd* :default [_ _] nil)

(defn- connector-quickadd-button
  "Original: eMg. A press and release adds a connected object (OLg); a drag
  past 5px draws a connector out of that side (aMg).
  While hovered it previews the connector and object it would add (NLg).
  Its icon shows when the new object would branch off beside others there,
  as planned when it appears (t1d's :branch)."
  [object vk dir]
  (let [hover? (r/atom false)
        branch (:branch (quickadd/plan @flow/app-db vk object dir))]
    (fn [object vk dir]
      [:g {:on-mouse-out (fn [] nil)}
       (when @hover?
         (let [{:keys [connector to-object existing-object?]} (quickadd/plan @flow/app-db vk object dir)]
           ^{:key "placeholder"}
           ;; A placeholder connector draws at half opacity (nBd with Awb).
           [:g (some-> (get-in connector [:data :gfx]) (assoc 1 {:style {:opacity 0.5}}))
            (when-not existing-object? (get-in to-object [:data :gfx]))]))
       [overlay-button {:viewport-key vk
                        :button-hover?- hover?
                        :center (edge-center (object-rect object) dir)
                        :icon (let [flip? (<sub :board.quickadd.state/flip-quickadd-dir?)]
                                (case branch
                                  :left (if flip? :quickadd-branch-right-20 :quickadd-branch-left-20)
                                  :right (if flip? :quickadd-branch-left-20 :quickadd-branch-right-20)
                                  :quickadd-first-20))
                        :pos dir
                        :mini-pos dir
                        :data-wc (str "quickadd-connector-" (name dir))
                        :on-mouse-down (fn [^js e]
                                         (.preventDefault e)
                                         (.stopPropagation e)
                                         (let [start {:x (.-pageX e) :y (.-pageY e)}]
                                           (letfn [(stop! []
                                                     (.removeEventListener js/window "mouseup" up true)
                                                     (.removeEventListener js/window "mousemove" move true))
                                                   (up [^js _e]
                                                     (stop!)
                                                     (quickadd/add-in-direction! vk (quickadd/plan @flow/app-db vk object dir)))
                                                   ;; Past 5px, a connector comes out instead (aMg).
                                                   (move [^js e]
                                                     (let [p {:x (.-pageX e) :y (.-pageY e)}]
                                                       (when (< 5 (js/Math.hypot (- (:x p) (:x start)) (- (:y p) (:y start))))
                                                         (stop!)
                                                         (move-anchor/drag-out! vk object dir p))))]
                                             (.addEventListener js/window "mouseup" up true)
                                             (.addEventListener js/window "mousemove" move true))))}]])))

(defn connector-quickadd
  "Quick-add arrows on each side of a shape, in the diagram mode.
  Original: fMg (shown per :board.quickadd.state/show-connector-quickadd?, w1d)."
  [object vk]
  (when (= :flowchart (<sub :board.toolbar.mode.state/toolbar-mode-for vk))
    [:<>
     (for [dir [:up :left :down :right]]
       ^{:key dir} [connector-quickadd-button object vk dir])]))

(defmethod quickadd* :shape [object vk] [connector-quickadd object vk])

(defn- related-ids
  "The object, its ancestors and its children: they don't block quick add.
  Original: DVg (all-parent-object-ids and object-children-ids)."
  [items object]
  (let [id (:item-id object)]
    (into (conj (set (->> (iterate #(get items (get-in % [:data :parent-object-id])) object)
                          rest (take-while some?) (map :item-id)))
                id)
          (keep (fn [[cid o]] (when (and (not (:deleted o)) (= id (get-in o [:data :parent-object-id]))) cid)))
          items)))

(defn sticky-quickadd
  "Buttons on the free sides of a sticky note. Original: JVg."
  [object vk]
  (let [r (object-rect object)
        related (related-ids (<sub :items.state/parent-children (:file-id vk)) object)]
    [:g
     (doall
      (for [dir [:up :right :down :left]
            :let [blockers (remove related (<sub :board.object.state.bounds/objects-touching-rect (:file-id vk)
                                                 (neighbor-rect r dir 24)))]
            :when (empty? blockers)]
        ^{:key dir} [quickadd-button object vk dir]))]))

(defn- mindmap-quickadd-button
  "Original: z0g."
  [_object _vk _kind _side]
  (let [hover? (r/atom false)]
    (fn [object vk kind side]
      (let [zoom (<sub ::viewport/zoom vk)
            r (object-rect object)
            ;; Around the node, 20px out to the sides and 17 up and down, or past
            ;; the collapse button for a node with children (n0g).
            [gx gy] (if (and (= :child kind) (<sub :board.mindmap.state/has-collapse-button? object))
                      (let [b (+ 40 (* zoom 12))] [b b])
                      [(* zoom 20) (* zoom 17)])
            g {:x (- (:x r) gx) :y (- (:y r) gy) :width (+ (:width r) (* 2 gx)) :height (+ (:height r) (* 2 gy))}
            center (case side :right (point-at g :right :center) :left (point-at g :left :center)
                         :top (point-at g :center :top) :bottom (point-at g :center :bottom))
            [sx sy] (cond-> (case (get-in object [:data :inherited-style :side]) :left [-1 1] :top [1 -1] [1 1])
                      (= :left side) (assoc 0 -1)
                      (= :top side) (assoc 1 -1))]
        [overlay-button {:viewport-key vk
                         :center center
                         :icon (let [{:keys [layout lines]} (merge (get-in object [:data :inherited-style])
                                                                   (get-in object [:data :style]))
                                     v? (= :vertical layout)]
                                 (if (= :child kind)
                                   (if v? :quickadd-mindmap-child-vert-20 :quickadd-mindmap-child-horiz-20)
                                   (keyword (str "quickadd-mindmap-sibling-" (if v? "vert" "horiz") "-"
                                                 (if (= :angular lines) "angular" "curvy") "-20"))))
                         :button-hover?- hover?
                         :transform (str "scale(" sx " " sy ") translate(" (if (neg? sx) -20 0) " " (if (neg? sy) -20 0) ")")
                         :on-mouse-down (fn [^js e] (.preventDefault e) (.stopPropagation e))
                         :on-click (fn []
                                     (case kind
                                       :child (flow/dispatch :board.mindmap.state/add-child-node vk (:item-id object)
                                                             :data {:inherited-style {:side side}})
                                       :sibling-after (flow/dispatch :board.mindmap.state/add-sibling vk (:item-id object) :after)
                                       :sibling-before (flow/dispatch :board.mindmap.state/add-sibling vk (:item-id object) :before)))}]))))

(defn- mindmap-quickadd
  "A node's add-child and add-sibling buttons. Original: A0g / q0g.
  None on a collapsed node; a root gets one on each side."
  [object vk]
  (when-not (or (get-in object [:data :style :collapsed?]) (get-in object [:data :inherited-style :collapsed?]))
  (let [side (get-in object [:data :inherited-style :side])
        vertical? (= :vertical (or (get-in object [:data :style :layout]) (get-in object [:data :inherited-style :layout])))
        after (if (#{:top :bottom} side) :right :bottom)
        buttons (cond
                  (zero? (get-in object [:data :level] 0)) (if vertical? [[:child :top] [:child :bottom]] [[:child :left] [:child :right]])
                  vertical? [[:child (or side :bottom)] [:sibling-after after] [:sibling-before ({:right :left :bottom :top} after)]]
                  :else [[:child (or side :right)] [:sibling-after after]])]
    [:g
     (for [[kind s] buttons]
       ^{:key s} [mindmap-quickadd-button object vk kind s])])))

(defmethod quickadd* :mindmap [object vk] [mindmap-quickadd object vk])

(defmethod quickadd* :simple-note [object vk]
  ;; Not while a voting session runs. Original: s3d.
  (when (<sub :board.simple-note.state/show-quickadd? (:file-id vk))
    [sticky-quickadd object vk]))

(defn supports-text? [object] (draw/supports-rtf? object))
