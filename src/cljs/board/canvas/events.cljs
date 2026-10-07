(ns board.canvas.events
  "What a press or release on an object does, per object type. By default a
  press starts moving it (selecting it on the first movement, or on release
  when it didn't move), and a release on the only selected text object starts
  editing its text. Original: board.canvas.events on-mouse-down/on-mouse-up
  (eeh/neh, main.js:459168-459200) and their defaults $Of/aPf
  (main.js:238690-238716)."
  (:require [board.object.model :refer [locked? object-type]]
            [board.link.object]
            [board.canvas.draw :as draw]
            [board.canvas.pointer.touch :as touch]
            [board.hover.state]
            [board.connector.state.navigate :as navigate]
            [board.editor.canvas :as editor-canvas]
            [board.mindmap.canvas :as mindmap-canvas]
            [board.mindmap.state.collapse :as collapse]
            [board.editor.state]
            [board.group.state :as group]
            [board.canvas.state :as canvas]
            [board.input.state :as input]
            [board.object.render :as render]
            [board.selection.state :as selection]
            [board.selection.views.multiselect :as multiselect]
            [board.pointer.state.busy]
            [board.state.access]
            [clojure.string :as str]
            [editor.ref.preview.state :as ref-preview]
            [geom.rect :as rect]
            [items.state.access]
            [red.router :as router]
            [uni.flow :as flow]))

(defmulti on-mouse-down
  "(on-mouse-down vk object event board-pos)"
  (fn [_vk object _e _pos] (object-type object)))

(defmulti on-mouse-up
  "(on-mouse-up vk object event board-pos)"
  (fn [_vk object _e _pos] (object-type object)))

(defmulti on-click
  "(on-click vk object event board-pos): a click on the object, by type (a
  link opens). Original: geh."
  (fn [_vk object _e _pos] (object-type object)))

(defmethod on-click :default [_ _ _ _] nil)

(defmulti on-double-click
  "(on-double-click vk object event): by default selects what a double click
  on the object selects, one group further in. Original: reh."
  (fn [_vk object _e] (object-type object)))

(defmethod on-double-click :default [vk object ^js e]
  (flow/dispatch ::selection/select-object vk object :enter-group? true :direct? false)
  (.stopPropagation e))

;; A mind map node handles its own double clicks.
(defmethod on-double-click :mindmap [_ _ ^js e] (.stopPropagation e))

(defn- left-button? [^js e] (zero? (.-button e)))
(defn- plain-left-button?
  "Original: n1a."
  [^js e]
  (and (left-button? e) (not (.-ctrlKey e))))

(defmulti click-anywhere-to-edit?
  "Whether a click anywhere on the object (not only on its text) edits it.
  Original: board.object.model/click-anywhere-to-edit? (T2)."
  object-type)
(defmethod click-anywhere-to-edit? :default [_] false)
(doseq [t [:text :mindmap :simple-note :shape :image :note :icon :w-annotation :w-icon :stack :w-tabs :w-group
           :w-input :w-tooltip :code]]
  (defmethod click-anywhere-to-edit? t [_] true))

(defonce ^:private hit-ctx (delay (.getContext (js/document.createElement "canvas") "2d")))

(defn- outline-contains?
  "Whether `pos` is inside the object's outline: its :outline-path, its
  :outline-rect, its :path, or its rect. Original: ADc with Pqb."
  [object {:keys [x y] :as pos}]
  (let [{:keys [outline-path outline-rect path rect]} (:data object)]
    (if-let [p (or outline-path path)]
      (.isPointInPath ^js @hit-ctx (js/Path2D. (if (string? p) p (render/path-d p))) x y "nonzero")
      (when-let [r (or outline-rect rect)] (rect/contains-point? r pos)))))

(defmulti mouse-inside-text-rect?
  "Whether a click at `pos` lands where it edits the object's text: anywhere
  in its outline for objects edited that way, else on one of its text
  blocks, else in its input rect. Original: YOf (XOf)."
  (fn [_vk object _pos] (object-type object)))
(defmethod mouse-inside-text-rect? :default [_ object pos]
  (cond
    (click-anywhere-to-edit? object) (outline-contains? object pos)
    (seq (get-in object [:data :content])) (some #(some-> (:rect %) (rect/contains-point? pos))
                                                 (vals (get-in object [:data :content])))
    (empty? (get-in object [:data :text])) nil
    :else (some-> (get-in object [:data :rect]) (rect/contains-point? pos))))

(defn- editable-on-click?
  "Whether a click on `object` edits its text: it is the only selected object,
  has text, and the click lands in its text area. Original: ZOf."
  [db vk object pos]
  (and (flow/sub db ::selection/selected-only-object-id? vk (:item-id object))
       (draw/supports-rtf? object)
       (mouse-inside-text-rect? vk object pos)))

(defn default-mouse-down
  "Original: $Of."
  [vk object ^js e pos]
  (when-not (= 1 (.-button e))
    (flow/dispatch ::canvas/save-mouse-down-context {:item-id (:item-id object) :pos pos})
    (when-not (.isPropagationStopped e)
      (let [db @flow/app-db]
        (when (and (= 2 (.-button e)) (not (flow/sub db ::selection/selected-object-id? vk (:item-id object))))
          ;; Inside a selected group or frame the selection stays; else its
          ;; nearest group is selected, or the object (hEc, jEc).
          (let [items (get-in db [:items (:file-id vk) :woc :items])
                selected (flow/sub db ::selection/selected-object-ids vk)
                ancestors (take-while some? (rest (iterate #(get items (get-in % [:data :parent-object-id])) object)))
                in-selected? (some #(and (#{:group :frame} (get-in % [:data :object-type])) (selected (:item-id %))) ancestors)]
            (when-not in-selected?
              (flow/dispatch ::selection/select-object vk
                             (or (get items (group/nearest-group-id items object)) object)))))
        (if-not (flow/sub db :board.state.access/readwrite? vk)
          (when (left-button? e)
            (flow/dispatch ::selection/select-object vk object :multiselect? (.-shiftKey e) :direct? false)
            (.stopPropagation e))
          (do (multiselect/start-object-move! object vk e)
              (when (and (plain-left-button? e) (editable-on-click? db vk object pos))
                (flow/dispatch-sync ::input/will-set-input-object-id (:item-id object) vk))))))))

(defn default-mouse-up
  "Original: aPf."
  [vk object ^js e pos]
  (if (locked? object)
    (let [{down-id :item-id down-pos :pos} (flow/sub @flow/app-db ::canvas/mouse-down-context)]
      (when (and (= (:item-id object) down-id) down-pos
                 (< (js/Math.abs (- (:x pos) (:x down-pos))) 4) (< (js/Math.abs (- (:y pos) (:y down-pos))) 4))
        (flow/dispatch ::selection/select-object vk object :multiselect? (.-shiftKey e) :direct? false)))
    (let [db @flow/app-db]
      (when (and (plain-left-button? e)
                 (flow/sub db ::input/will-set-input-object-id? (:item-id object) vk)
                 (editable-on-click? db vk object pos))
        (flow/dispatch ::input/set-input-object-id (:item-id object) vk :click-pos pos)))))

(defn hitbox-at
  "The first of the object's hitboxes (a checklist box, a link, …) under
  `pos`. Original: board.editor.gfx.extra-data/hitbox-collision (dPf)."
  [object pos]
  (editor-canvas/hitbox-collision object pos))

(flow/reg-sub ::link-under-pointer
              ;; The href of the link in the text of the object the pointer is over,
              ;; at board point `pos`. Original: ure (for vre).
              (fn [db vk pos]
                (when-let [object (flow/sub db :board.hover.state/top-hover-object vk)]
                  (let [hitbox (hitbox-at object pos)
                        href (get-in hitbox [:element :href])]
                    (when (and (= :a (get-in hitbox [:element :tag])) (string? href) (seq href))
                      href)))))

(defmulti clickable-in-pan-mode?
  "Whether a press on `object` at `pos` with the Pan tool goes to the object
  rather than panning: on a link or a reference, and on connectors.
  Original: board.canvas.events/clickable-in-pan-mode? ($9g).
  A stack's buttons (YAh) are in board.plan.stack.canvas, a note's in
  board.plan.note.canvas, a link's open button (zAh) in board.link.canvas, a
  task's (a press goes to the card unless presenting) in board.plan.task.canvas."
  (fn [_vk object _pos] (object-type object)))
(defmethod clickable-in-pan-mode? :default [_ object pos]
  (contains? #{:ref :a} (get-in (hitbox-at object pos) [:element :tag])))
(defmethod clickable-in-pan-mode? :connector [_ _ _] true)
(defmethod clickable-in-pan-mode? :mindmap [_ object pos]
  (mindmap-canvas/on-button? @flow/app-db object pos))

(defn- hitbox-under
  "The hitbox under `pos`, unless another pointer operation is under way."
  [object pos]
  (when-not (flow/sub @flow/app-db :board.pointer.state.busy/pointer-busy?)
    (hitbox-at object pos)))

(defmulti hitbox-mouse-down
  "A press on a hitbox, by its element's tag. Original:
  board.editor.canvas/on-mouse-down (ePf)."
  (fn [hitbox _vk _object _e _pos] (get-in hitbox [:element :tag])))
(defmethod hitbox-mouse-down :default [_ vk object e pos] (default-mouse-down vk object e pos))

(defmulti hitbox-mouse-up
  "A release on a hitbox, by its element's tag. Original:
  board.editor.canvas/on-mouse-up (gPf).
  A mention (:ref) opens the item it names."
  (fn [hitbox _vk _object _e _pos] (get-in hitbox [:element :tag])))
(defmethod hitbox-mouse-up :default [_ vk object e pos] (default-mouse-up vk object e pos))

(defn- open-url!
  "Original: Lr."
  [url]
  (try (js/window.open url "_blank" "noopener,noreferrer")
       (catch :default e (js/console.warn "Cannot open URL" url e))))

(defn- app-route
  "The route of a link into this app (same origin), if the router has one.
  Original: zeb."
  [href]
  (let [origin (.-origin js/location)]
    (when (str/starts-with? href origin)
      (router/url->route (subs href (count origin))))))

(defmethod hitbox-mouse-up :ref [hitbox vk object e pos]
  ;; A release on a mention of an item opens it; people and teams have no action.
  ;; Original: the :ref gPf.
  (if-let [item-id (get-in hitbox [:element :item-id])]
    (do (flow/dispatch (keyword "app.boot" "open-item") item-id) true)
    (default-mouse-up vk object e pos)))

(defmethod hitbox-mouse-up :a [hitbox _vk _object ^js e _pos]
  ;; A release on a link opens it (not on a right click), instead of
  ;; editing the text. Original: the :a gPf with HPf and Lr.
  ;; Links into the app itself navigate in place; others open a tab (zeb).
  (let [href (get-in hitbox [:element :href])]
    (when (and (string? href) (not (str/blank? href)))
      (when (touch/from-touch? e) (touch/allow-default!))
      (.preventDefault e)
      (.stopPropagation e)
      (when-not (= 2 (.-button e))
        (if-let [route (app-route href)]
          (flow/dispatch :red.router/go route)
          (open-url! href))))))

(defn toggle-checklist-item
  "Checks (or unchecks) checklist block `block-id` and the checklist blocks
  nested under it. Original: e2b."
  [content block-id]
  (let [ordered (sort-by (comp str :idx val) content)
        block (get content block-id)
        quote-level #(get % :quote-level 0)
        indent #(get % :indent 0)
        nested (take-while (fn [[_ b]] (and (= (quote-level b) (quote-level block)) (> (indent b) (indent block))))
                           (rest (drop-while #(not= block-id (key %)) ordered)))
        checked? (not (:checked? block))]
    (reduce (fn [content [id b]] (if (= :checklist (:tag b)) (assoc-in content [id :checked?] checked?) content))
            content (cons [block-id block] nested))))

(defmethod hitbox-mouse-up :checklist [hitbox vk object ^js e _pos]
  ;; Checking an item, for anyone who can edit the board.
  (when (flow/sub @flow/app-db :items.state.access/can-write-content? (:file-id vk))
    (.preventDefault e)
    (flow/debounce-dispatch! 50 :board.editor.state/update-content-via-editor
                             (:item-id object) toggle-checklist-item (get-in hitbox [:element :block-id]))))

(defmulti hitbox-mouse-enter
  "The pointer entering a hitbox; returns db. Original:
  board.editor.canvas/on-mouse-enter (S1m)."
  (fn [_db hitbox _vk _object _pos] (get-in hitbox [:element :tag])))
(defmethod hitbox-mouse-enter :default [db _ _ _ _] db)

(defmulti hitbox-mouse-leave
  "The pointer leaving a hitbox; returns db. Original:
  board.editor.canvas/on-mouse-leave (T1m)."
  (fn [_db hitbox _vk _object _pos] (get-in hitbox [:element :tag])))
(defmethod hitbox-mouse-leave :default [db _ _ _ _] db)

;; A mention of a board or doc: its preview card after a moment. Original:
;; the :ref S1m and T1m (item-hover-preview).
(defmethod hitbox-mouse-enter :ref [db hitbox _ _ _]
  (if-let [item-id (get-in hitbox [:element :item-id])]
    (ref-preview/hover db item-id nil)
    db))
(defmethod hitbox-mouse-leave :ref [db _ _ _ _] (ref-preview/leave db))

(defmulti on-mouse-move
  "(on-mouse-move db vk object board-pos) -> db, for the object under the
  pointer. Original: board.canvas.events/on-mouse-move (ieh)."
  (fn [_db _vk object _pos] (object-type object)))

(defmethod on-mouse-move :default [db vk object pos]
  ;; Remembers the hitbox under the pointer (the mouse-enter context),
  ;; telling the hitboxes it leaves and enters.
  (let [hitbox (when-not (flow/sub db :board.pointer.state.busy/pointer-busy?) (hitbox-at object pos))
        context (flow/sub db ::canvas/mouse-enter-context vk)]
    (if (= hitbox (:hitbox context))
      db
      (cond-> (canvas/save-mouse-enter-context db vk (when hitbox {:item-id (:item-id object) :hitbox hitbox :pos pos}))
        context (hitbox-mouse-leave (:hitbox context) vk object pos)
        hitbox (hitbox-mouse-enter hitbox vk object pos)))))

(defn rtf-mouse-down
  "A press on an object with text: its hitbox's handler, if any. Original: fPf."
  [vk object e pos]
  (if-let [hitbox (hitbox-under object pos)]
    (hitbox-mouse-down hitbox vk object e pos)
    (default-mouse-down vk object e pos)))

(defn rtf-mouse-up
  "Original: hPf."
  [vk object e pos]
  (if-let [hitbox (hitbox-under object pos)]
    (hitbox-mouse-up hitbox vk object e pos)
    (default-mouse-up vk object e pos)))

(defmethod on-mouse-down :default [vk object e pos]
  (if (draw/supports-rtf? object) (rtf-mouse-down vk object e pos) (default-mouse-down vk object e pos)))
(defmethod on-mouse-up :default [vk object e pos]
  (if (draw/supports-rtf? object) (rtf-mouse-up vk object e pos) (default-mouse-up vk object e pos)))

;; Original: the :mindmap eeh: its collapse button collapses it, its badge
;; expands it, and only presses inside the node reach its text.
(defmethod on-mouse-down :mindmap [vk object ^js e pos]
  (let [db @flow/app-db]
    (cond
      (mindmap-canvas/on-collapse-button? db object pos)
      (do (.stopPropagation e) (flow/dispatch ::collapse/collapse-children vk (:item-id object)))
      (mindmap-canvas/on-collapsed-badge? object pos)
      (do (.stopPropagation e) (flow/dispatch ::collapse/expand-children (:item-id object)))
      (mindmap-canvas/on-link-button? object pos)
      (do (.stopPropagation e) (.preventDefault e)
          (js/window.open (board.link.object/normalize-url (get-in object [:data :url])) "_blank" "noopener,noreferrer"))
      (some-> (get-in object [:data :rect]) (rect/contains-point? pos))
      (rtf-mouse-down vk object e pos))))

;; Original: the :connector eeh. With cmd/ctrl held or in pan mode, a press
;; follows the connector.
;; A press on the label of a selected connector starts editing it (tnh, wLg; the
;; same events as the original's), and a shift-press there adds the connector to
;; the selection (wLg, board.selection.views/label-drag!).
(defmethod on-mouse-down :connector [vk object e pos]
  (if (flow/sub @flow/app-db ::navigate/navigate-on-click? vk)
    (flow/dispatch ::navigate/handle-nav-click vk object)
    (default-mouse-down vk object e pos)))
