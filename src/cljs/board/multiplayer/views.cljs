(ns board.multiplayer.views
  "Other people on the board: their cursors with name labels, outlines
  around what they have selected, edit or move, and the rects they drag to
  select; and this client's own pointer, selection and so on, shared with
  them. Original: fch (cursor layer), ech (object overlays), Nbh/Mbh (one
  cursor) and Jbh/Ibh (the pointer broadcaster), main.js:318729-319030.
  The objects themselves follow another person's move (board.multiplayer.moves)."
  (:require [account.state.user]
            [common.avatar :as avatar]
            [app.api :as api]
            [board.multiplayer.api :as mp-api]
            [board.multiplayer.moves]
            [board.multiplayer.state :as mp]
            [board.hover.views :as hover]
            [board.object.state.moving]
            [board.object.state.transient :as transient]
            [board.multiplayer.smooth :as smooth]
            [board.multiplayer.strokes :as strokes]
            [red.color :as colors]
            [board.selection.state]
            [board.table.model :as table-model]
            [common.table.selection.state :as table-selection]
            [board.viewport.main.state]
            [board.viewport.state :as viewport]
            [items.realtime.state :as realtime]
            [items.state]
            [geom.rect :as rect]
            [red.react :as react]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private label-font "500 12px Dinsical, system-ui, sans-serif")

(defonce ^:private measure-ctx (delay (.getContext (js/document.createElement "canvas") "2d")))

(defn- text-width
  "Width of a name label's text. Original: Kbh."
  [text]
  (let [^js ctx @measure-ctx]
    (set! (.-font ctx) label-font)
    (js/Math.ceil (.-width (.measureText ctx text)))))

;; ---------------------------------------------------------------------------
;; Drawn every frame: others' cursors and the rects they drag to select move
;; with their smoothed pointer (board.multiplayer.smooth), set on the elements
;; directly rather than rendered (a render a frame for each would be the
;; board's whole cursor layer). The original draws each pointer where its
;; last message put it (Mbh, no transition but the fade).

(defonce ^:private cursor-els
  ;; connection -> #js {:el the cursor's group, :pos its pos as rendered}
  (js/Map.))
(defonce ^:private rect-els
  ;; connection -> #js {:el the selection rect, :origin, :pos}
  (js/Map.))

(defn- pointer-at
  "Where `connection`'s pointer is drawn at `at`: smoothed, else as heard."
  [connection heard at]
  (if-let [[x y] (smooth/value connection :pos at)] {:x x :y y} heard))

(defn- set-place! [^js el {:keys [x y]}]
  (when (and (number? x) (number? y))
    (.setAttribute el "x" x)
    (.setAttribute el "y" y)))

(defn- set-rect! [^js el {ox :x oy :y} {:keys [x y]}]
  (when (and (number? x) (number? y))
    (.setAttribute el "x" (min ox x))
    (.setAttribute el "y" (min oy y))
    (.setAttribute el "width" (js/Math.abs (- x ox)))
    (.setAttribute el "height" (js/Math.abs (- y oy)))))

(defn- draw-pointers
  "Puts the cursors and selection rects where the pointers are drawn now;
  truthy while one still moves."
  [at]
  (.forEach cursor-els (fn [^js c connection] (when (.-pos c) (set-place! (.-el c) (pointer-at connection (.-pos c) at)))))
  (.forEach rect-els (fn [^js c connection] (set-rect! (.-el c) (.-origin c) (pointer-at connection (.-pos c) at))))
  (smooth/any-moving? :pos at))

(defonce ^:private pointer-drawer (smooth/on-frame! ::pointers draw-pointers))

;; Others' strokes as they draw them (board.multiplayer.strokes): a path each, in
;; the layers of the boards open (board id -> group), set every frame they grow.
(defonce ^:private stroke-layers (js/Map.))

(defn- stroke-path
  "The path of `connection`'s stroke in layer `g`, made when missing."
  [^js g connection]
  (or (.querySelector g (str "path[data-stroke-of='" connection "']"))
      (let [el (js/document.createElementNS "http://www.w3.org/2000/svg" "path")]
        (.setAttribute el "data-stroke-of" connection)
        (.appendChild g el)
        el)))

(defn- draw-strokes [at]
  (let [[found more] (strokes/current at)]
    (.forEach stroke-layers
              (fn [^js g board]
                (let [here (filter (fn [^js e] (= board (aget e 2))) found)
                      ids (set (map #(aget % 0) here))]
                  (doseq [^js e here
                          :let [attrs (aget e 1)
                                ^js el (stroke-path g (aget e 0))]]
                    (if attrs
                      (doseq [[k v] attrs] (.setAttribute el (name k) (if (keyword? v) (name v) (str v))))
                      (.setAttribute el "d" "")))
                  (doseq [^js el (array-seq (.querySelectorAll g "path[data-stroke-of]"))]
                    (when-not (contains? ids (.getAttribute el "data-stroke-of")) (.remove el))))))
    more))

(defonce ^:private stroke-drawer (smooth/on-frame! ::strokes draw-strokes))

(defn- stroke-layer
  "Where others' strokes being drawn on board `file-id` go (drawn every frame,
  not rendered)."
  [file-id]
  (let [ref (fn [el] (if el (do (.set stroke-layers (str file-id) el) (smooth/kick!)) (.delete stroke-layers (str file-id))))]
    (fn [_] [:g {:ref ref :data-wc "remote-strokes"}])))

(defn- cursor
  "One person's pointer: the arrow and their name, kept the same size on
  screen at any zoom (`scale` is board units per pixel). It fades out where
  it was when the pointer leaves the board. Original: Mbh."
  [connection _user _pos _scale]
  (let [last-pos (atom nil)
        ref (fn [^js el]
              (if el
                (let [pos @last-pos]
                  (.set cursor-els connection #js {:el el :pos pos})
                  (set-place! el (pointer-at connection pos (smooth/now)))
                  (smooth/kick!))
                (.delete cursor-els connection)))]
    (fn [connection {:keys [name color]} pos scale]
      (let [shown (or pos @last-pos)
            label (or (not-empty name) "Someone")
            width (text-width label)
            w (+ 16 width)]
        (reset! last-pos shown)
        (some-> (.get cursor-els connection) (aset "pos" pos))
        (smooth/kick!)
        (when shown
          ;; (Its place, x and y, is set every frame: draw-pointers.)
          [:svg {:ref ref :width (* scale w) :height (* scale 29)
                 :view-box (str "0 0 " w " 29") :opacity (if pos 1 0)
                 :style {:transition "opacity .2s" :overflow :visible}
                 :data-collaborator label}
           [:path {:d "M.514 1.663L2.36 12.666c.148.882 1.286 1.134 1.803.418l2.893-4.007s0 0 0 0L11.8 7.588c.85-.266.956-1.428.159-1.837L1.963.612C1.239.24.376.842.514 1.662z"
                   :stroke "#FFFFFF" :stroke-width 1 :fill color}]
           [:rect {:x 9 :y 12 :width (+ width 7) :height 17 :rx 2 :ry 2 :fill color}]
           [:text {:x 13 :y 24 :text-anchor :start :font-family "Dinsical, system-ui, sans-serif"
                   :font-size 12 :font-weight 500 :fill "#FFFFFF"}
            label]])))))

(defn- outline
  "An object's outline in someone's color, `scale` board units to a pixel,
  moved by `delta` when given. Original: Qbh."
  [object color scale delta]
  (when-let [d (some-> object hover/outline-path)]
    [:path (cond-> {:d d :fill :none :stroke color :stroke-width (* 2 scale)
                    :stroke-linecap :round :stroke-linejoin :round :pointer-events :none}
             delta (assoc :transform (str "translate(" (:x delta) " " (:y delta) ")")))]))

(defn- shown-object
  "The object `id` of the board, unless it is gone. Original: RAc."
  [file-id id]
  (let [object (<sub :items.state/item file-id id)]
    (when (and object (not (:deleted object))) object)))

(def ^:private edit-icon
  "M13.783 3.13a.443.443 0 01.626 0l1.461 1.46a.443.443 0 010 .627l-.939.939-2.087-2.087.94-.94zM14.096 6.99L12.01 4.905 7.132 9.78a.45.45 0 00-.132.318v1.45c0 .25.202.451.45.451H8.9a.45.45 0 00.319-.132l4.877-4.877z")

(defn- selection-outlines
  "Outlines around what someone has selected, except what is being moved
  (the move has its own). Original: ach with $bh."
  [file-id {:keys [selection color]} moving-ids scale]
  (into [:g]
        (for [id selection
              :when (not (contains? moving-ids id))
              :let [object (shown-object file-id id)]
              :when object]
          ^{:key (str id)} [outline object color scale nil])))

(defn- cell-outlines
  "What someone has selected of a table's cells, outlined in their color."
  [file-id {:keys [cells color]} scale]
  (into [:g]
        (for [[id sel] cells
              :let [table (shown-object file-id id)]
              :when (and table (= :fresh-table (get-in table [:data :object-type])))
              :let [{:keys [x y width height]} (table-model/selection-rect table sel)]]
          ^{:key (str id)} [:rect {:x x :y y :width width :height height :fill :none :stroke color
                                   :stroke-width (* 2 scale) :rx 2}])))

(defn- input-tag
  "The outline of the object someone is editing, and under it a tag with
  their name and a pencil. Original: Vbh with Sbh and Rbh."
  [file-id {:keys [input-object color name]} scale]
  (when-let [object (some->> input-object (shown-object file-id))]
    (when-let [{:keys [x y height]} (get-in object [:data :rect])]
      (let [label (or (not-empty name) "Someone")
            width (+ 24 (text-width label))]
        [:g
         [outline object color scale nil]
         [:svg {:x x :y (+ y height (* 5 scale)) :width (* scale width) :height (* scale 17)
                :view-box (str "0 0 " width " 17") :overflow :visible}
          [:rect {:x 0 :y 0 :width width :height 17 :rx 2 :ry 2 :fill color}]
          [:path {:d edit-icon :fill "#FFFFFF"}]
          [:text {:x 21 :y 12 :text-anchor :start :font-family "Dinsical, system-ui, sans-serif"
                  :font-size 12 :font-weight 500 :fill "#FFFFFF"}
           label]]]))))

(defn- moved-outline
  "The outline of object `id` someone is dragging, where it is drawn (its
  render copy, which their move moves every frame)."
  [file-id id color scale]
  (when-let [object (<sub ::transient/object file-id id)]
    (when-not (:deleted object)
      [outline object color scale nil])))

(defn- move-outlines
  "Outlines of the objects someone is dragging, where they have got them to.
  Original: Ybh with Xbh."
  [file-id {:keys [moving color]} scale]
  (when moving
    (into [:g]
          (for [id (:ids moving)]
            ^{:key (str id)} [moved-outline file-id id color scale]))))

(defn- selection-rect
  "The rect someone is dragging to select with: from where they began to
  their pointer (drawn with it, every frame). Original: cch."
  [connection _user _scale]
  (let [ref (fn [^js el] (if el (smooth/kick!) (.delete rect-els connection)))]
    (fn [connection {:keys [selection-rect pos color]} scale]
      (when (and selection-rect pos)
        (let [origin (:origin selection-rect)
              {:keys [x y]} (pointer-at connection pos (smooth/now))
              {ox :x oy :y} origin]
          [:rect {:ref (fn [el] (when el (.set rect-els connection #js {:el el :origin origin :pos pos})) (ref el))
                  :x (min ox x) :y (min oy y)
                  :width (js/Math.abs (- x ox)) :height (js/Math.abs (- y oy))
                  :stroke-width scale :stroke color :fill (or (colors/with-alpha color 0.05) :none)}])))))

(defn- object-overlays
  "What everyone else is doing to objects: what they have selected, edit and
  move, and the rects they drag. Original: ech."
  [file-id users scale]
  (let [moving-ids (into (or (<sub :board.object.state.moving/all-moving-object-ids) #{})
                         (mapcat (comp :ids :moving val))
                         users)]
    [:g
     (for [[connection user] users]
       ^{:key (str "s" connection)} [selection-outlines file-id user moving-ids scale])
     (for [[connection user] users]
       ^{:key (str "c" connection)} [cell-outlines file-id user scale])
     (for [[connection user] users]
       ^{:key (str "i" connection)} [input-tag file-id user scale])
     (for [[connection user] users]
       ^{:key (str "m" connection)} [move-outlines file-id user scale])
     (for [[connection user] users]
       ^{:key (str "r" connection)} [selection-rect connection user scale])]))

(defn cursors
  "Everyone else's cursors, and what they do to objects. Original: fch and ech."
  [{:keys [file-id] :as vk}]
  (let [scale (<sub ::viewport/zoom vk)
        users (<sub ::mp/file-users file-id)]
    (if (<sub ::mp-api/force-hide-cursors? vk)
      [:g {:pointer-events :none}]
      [:g {:pointer-events :none}
       [stroke-layer file-id]
       (when-not (<sub ::mp-api/force-hide-object-overlays? vk)
         [object-overlays file-id users scale])
       (for [[connection user] users]
         ^{:key connection} [cursor connection user (:pos user) scale])])))

(defn- pointer-notifier
  "Tells the local presence where the pointer is, on every render (as the
  original does, Ibh), and that it left when it unmounts. Renders nothing."
  [{:keys [file-id] :as vk}]
  (r/with-let [_ nil]
    (let [over? (<sub ::viewport/pointer-over-canvas? vk)
          pos (when over? (<sub ::viewport/pointer-pos vk))
          visible (<sub ::viewport/visible-canvas-rect vk)]
      (flow/dispatch ::mp/notify-pointer-pos file-id (:viewport-id vk)
                     (when (and pos (rect/contains-point? visible pos)) pos))
      nil)
    (finally (flow/dispatch ::mp/notify-pointer-pos file-id (:viewport-id vk) nil))))

(defn- follow-controller
  "While following someone, moves this view where theirs is, and stops
  following when the person leaves or this view is moved by hand (it no longer
  is where the last followed view put it). Renders nothing. Original: the
  follow state Ckc/Ikc and the viewport messages of the followed connection."
  [{:keys [file-id] :as vk}]
  (let [connection (<sub ::mp/following file-id)
        user (when connection (<sub ::mp/file-user file-id connection))
        view (:view user)
        zoom (<sub ::viewport/zoom vk)
        offset (<sub ::viewport/stage-offset vk)
        applied (react/use-ref nil)
        go! (fn [rect]
              (flow/dispatch-sync ::viewport/zoom-to-rect vk rect :no-pad? true :following? true)
              (set! (.-current applied) {:zoom (flow/sub @flow/app-db ::viewport/zoom vk)
                                         :offset (flow/sub @flow/app-db ::viewport/stage-offset vk)}))]
    ;; Following: this view goes where the followed one is drawn (smoothed, as their pointer
    ;; is: board.multiplayer.smooth), every frame while it moves; at once when it starts.
    (react/use-effect
     (fn []
       (if-not connection
         js/undefined
         (let [shown (atom nil)
               k [::follow (str file-id)]]
           (smooth/on-frame! k (fn [at]
                                 (let [{z :zoom o :offset} (.-current applied)
                                       db @flow/app-db]
                                   (if (and z (or (not= z (flow/sub db ::viewport/zoom vk))
                                                  (not= o (flow/sub db ::viewport/stage-offset vk))))
                                     ;; Moved by hand since: no longer following (see below).
                                     (do (set! (.-current applied) nil)
                                         (flow/dispatch ::mp/unfollow file-id)
                                         false)
                                     (do (when-let [[x y w h] (smooth/value connection :view at)]
                                           (let [rect {:x x :y y :width w :height h}]
                                             (when (and z (not= rect @shown) (pos? w) (pos? h))
                                               (reset! shown rect)
                                               (go! rect))))
                                         (smooth/moving? connection :view at))))))
           (fn [] (smooth/on-frame! k nil)))))
     #js [connection])
    ;; The followed view changed (or following began): go there.
    (react/use-effect
     (fn []
       (when (and connection view)
         (if (.-current applied)
           (smooth/kick!)
           (go! (or (when-let [[x y w h] (smooth/value connection :view)]
                      (when (and (pos? w) (pos? h)) {:x x :y y :width w :height h}))
                    view))))
       js/undefined)
     #js [connection (pr-str view)])
    ;; The followed person left.
    (react/use-effect
     (fn []
       (when (and connection (nil? user)) (flow/dispatch ::mp/unfollow file-id))
       js/undefined)
     #js [connection (some? user)])
    ;; This view was moved by hand.
    (react/use-effect
     (fn []
       ;; (Compared with the view now, not as rendered: following may have moved it again since.)
       (let [{z :zoom o :offset} (.-current applied)
             zoom (flow/sub @flow/app-db ::viewport/zoom vk)
             offset (flow/sub @flow/app-db ::viewport/stage-offset vk)]
         (when (and connection z (or (not= z zoom) (not= o offset)))
           (set! (.-current applied) nil)
           (flow/dispatch ::mp/unfollow file-id)))
       js/undefined)
     #js [zoom (pr-str offset)])
    (when-not connection (set! (.-current applied) nil))
    nil))

(defn- presence
  "What this client shares on its board: its pointer, selection, name, view and
  the local presence's moves, edit and selection rect."
  [{:keys [selection user local following cells view]}]
  (cond-> {:pos (:pos local)
           :selection (mapv str selection)
           :name (or (not-empty (:name user)) (:email user))
           :view (some->> view (into {} (map (fn [[k v]] [k (js/Math.round v)]))))}
    (seq cells) (assoc :cells cells)
    (:input-object local) (assoc :input-object (str (:input-object local)))
    (:moving local) (assoc :moving (:moving local))
    (:resizing local) (assoc :resizing (:resizing local))
    (:stroke local) (assoc :stroke (:stroke local))
    (:selection-rect local) (assoc :selection-rect (:selection-rect local))
    ;; Whom it follows: the server sends their state wherever they are.
    following (assoc :following (str following))))

(defn- presence-inputs
  "The inputs of `presence` for viewport `vk`, read with `sub-of` (a
  subscription's value, reactive or not)."
  [sub-of {:keys [file-id] :as vk}]
  (let [selection (sub-of :board.selection.state/selected-object-ids vk)]
    {:selection selection
     :user (sub-of :account.state.user/user)
     :local (sub-of ::mp/local-presence file-id)
     :following (sub-of ::mp/following file-id)
     ;; The cells selected in the tables selected.
     :cells (into {} (keep (fn [id] (when-let [sel (sub-of ::table-selection/selection id)]
                                      [(str id) (select-keys sel [:anchor :focus :kind])])))
                  selection)
     :view (some-> (sub-of ::viewport/visible-canvas-rect vk) (select-keys [:x :y :width :height]))}))

(defn- presence-sender
  "Sends the local presence to the server whenever it, or the selection,
  changes. A component of its own, so that its changes do not make the
  pointer notifier render (and dispatch) again. Renders nothing."
  [{:keys [file-id] :as vk}]
  (let [inputs (presence-inputs <sub vk)]
    (when (api/server-mode?)
      (realtime/send-presence! file-id (presence inputs)))
    nil))

;; A change of the local presence (a move starting or going on, an edit, a selection
;; rect) is sent as the change happens, not when the board next renders: a render
;; can come long after (the first one of a move, which takes the selection's chrome
;; and the contextbar down, is a long one), and the others would see the move late.
;; Sending stays throttled (realtime/send-presence!). Original: the QG messages
;; (MWc, OWc, PWc) go out from the move's events.
(defonce ^:private local-presence-watch
  (add-watch flow/app-db ::send-local-presence
             (fn [_ _ old new]
               (let [local (:board.multiplayer.state/local new)
                     local-before (:board.multiplayer.state/local old)]
                 (when (and (not (identical? local local-before)) (api/server-mode?))
                   (when-let [{:keys [file-id] :as vk} (flow/sub new :board.viewport.main.state/selected-file-viewport-key)]
                     (let [before (get local-before file-id)
                           after (get local file-id)]
                       (when (not= after before)
                         (realtime/send-presence! file-id (presence (presence-inputs #(apply flow/sub new %&) vk))
                                                  :now? (and (:moving after) (not (:moving before))))))))))))

(defn following-badge
  "While following someone, a pill at the top of the board with \"Following\", their
  avatar and their name, in their color. Original: gch (Following badge;
  main.js:319053); the original hides it while another overlay says so (Ekc)."
  [{:keys [file-id]}]
  (when-let [connection (<sub ::mp/following file-id)]
    (when-let [{:keys [name color initials] :as user} (<sub ::mp/file-user file-id connection)]
      [:div {:data-wc "following-badge"
             :style {:position :absolute :left "50%" :top 12 :transform "translateX(-50%)" :z-index 5
                     :display :flex :align-items :center :gap 6 :padding "4px 10px 4px 6px"
                     :border-radius 14 :font-size 12 :font-weight 700 :color "#fff" :pointer-events :none
                     :background-color (or color "#6c4cf0")}}
       [:span "Following"]
       [:span {:style {:margin "0 2px" :box-shadow "0 0 0 1px rgba(255, 255, 255, 0.5)" :border-radius 10}}
        [avatar/avatar {:avatar {:color color :initials initials :name name} :size 20}]]
       [:span (or name "Anonymous")]])))

(defn- room-watcher
  "Has the board's objects heard as they change while it is open (rooms per
  board, items.realtime.state/watch!). Renders nothing."
  [{:keys [file-id]}]
  (react/use-effect
   (fn []
     (if (api/server-mode?)
       (do (realtime/watch! file-id)
           #(realtime/unwatch! file-id))
       js/undefined))
   #js [(str file-id)])
  nil)

(defn broadcaster
  "Shares this client's pointer (while over the canvas), selection, edited
  object, moves and selection rect on the board. Renders nothing.
  Original: Jbh/Ibh (notify-pointer-pos)."
  [vk]
  [:<> [:f> room-watcher vk] [pointer-notifier vk] [presence-sender vk] [:f> follow-controller vk]])
