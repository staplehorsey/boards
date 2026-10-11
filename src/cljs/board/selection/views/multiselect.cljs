(ns board.selection.views.multiselect
  "Dragging objects: a press on an object hands the pointer to a :move
  operation; the first movement past 4px selects the object (unless it was
  selected) and starts moving the selection; the release saves the move, or
  selects the object when it didn't move. Original:
  board.selection.views.multiselect (NOf, POf, zOf/zge, wOf, AOf, Uge;
  main.js:238440-238620, 459084-459143)."
  (:require [board.clipboard.state :as clipboard]
            [board.canvas.pointer.views :as pointer]
            [board.grid.state]
            [board.group.object.state :as group-object]
            [board.guides.model :as guides]
            [board.guides.state.toggle]
            [board.object.state.moving :as moving]
            [board.input.state :as input]
            [board.object.state.move :as move]
            [board.selection.state :as selection]
            [board.state.access]
            [board.undo.state :as undo]
            [board.viewport.auto-pan.views :as auto-pan]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(defn event-info
  "The parts of a mouse event the move handlers read. Original: ONf."
  [^js e]
  {:page-xy {:x (.-pageX e) :y (.-pageY e)} :shift? (.-shiftKey e) :ctrl? (.-ctrlKey e) :alt? (.-altKey e)
   :defmod? (if (.-metaKey e) true (.-ctrlKey e)) :buttons (.-buttons e)})

(defn- axis-lock-pos
  "Keeps `pos` on the axis it moved least from `start`. Original: pOf."
  [pos start]
  (if (< (js/Math.abs (- (:x start) (:x pos))) (js/Math.abs (- (:y start) (:y pos))))
    (assoc pos :x (:x start))
    (assoc pos :y (:y start))))

(defn- axis-lock
  "Original: xOf."
  [start pos]
  (if (< (js/Math.abs (- (:x start) (:x pos))) (js/Math.abs (- (:y start) (:y pos)))) :x :y))

(defn- register-move
  "The first real movement: select, then (with alt, or from the Duplicate
  button, on copies) start moving the selection. Original: wOf, I9e."
  [db {:keys [viewport-key start-pos moving-object-ids- move-registered?- did-register-move duplicate?]} alt?]
  (let [db (if did-register-move (did-register-move db) db)
        db (if (or duplicate? alt?) (clipboard/duplicate-for-move db viewport-key) db)
        ids (selection/selected-object-ids db viewport-key)]
    (reset! move-registered?- true)
    (if (every? #(get-in db [:items (:file-id viewport-key) :woc :items % :data :locked]) ids)
      db
      (do (reset! moving-object-ids- ids)
          (move/will-move-objects db viewport-key ids :start-pos start-pos :broadcast? true)))))

(defn- snap-moving?
  "Whether moving objects snap: up to 100, one of them snapping. Original: rOf."
  [db]
  (let [{:keys [selected-ids file-id]} (moving/fast-move db)
        items (get-in db [:items file-id :woc :items])]
    (and (<= (count selected-ids) 100)
         (boolean (some #(when-let [o (get items %)]
                           (guides/snap? o (get items (get-in o [:data :parent-object-id]))))
                        selected-ids)))))

(defn move-objects
  "Original: zOf/zge."
  [db {:keys [viewport-key start-pos start-page-xy moving-object-ids- move-registered?- update-during-move] :as ctx}
   {:keys [shift? alt? page-xy] :as info}]
  (if (and @moving-object-ids- (not= @moving-object-ids- (selection/selected-object-ids db viewport-key)))
    (do (pointer/cancel-operation! viewport-key) db)
    (let [pos (flow/sub db ::viewport/window->board-pos viewport-key page-xy)
          pos (if shift? (axis-lock-pos pos start-pos) pos)
          moved {:x (js/Math.abs (- (:x page-xy) (:x start-page-xy))) :y (js/Math.abs (- (:y page-xy) (:y start-page-xy)))}]
      (if (or @move-registered?- (>= (:x moved) 4) (>= (:y moved) 4))
        (let [db (if @move-registered?- db (register-move db ctx alt?))
              db (if (seq @moving-object-ids-)
                   (-> (move/move-moving-objects db {:viewport-key viewport-key
                                                     :pos pos
                                                     :snap? (and (not (flow/sub db :board.guides.state.toggle/no-snap?))
                                                                 (snap-moving? db))
                                                     :axis-lock (when shift? (axis-lock start-pos pos))})
                       (flow/dispatch-next ::input/unset-input-object-id :quiet))
                   db)]
          (if update-during-move (update-during-move db info) db))
        db))))

(flow/reg-event ::move-objects move-objects)

(def ^:private finish-reasons #{:touch-pan :release :lost-release :blur :missed-release :dispose :press})

(defn move-finish
  "Original: AOf."
  [db {:keys [viewport-key moving-object-ids- move-registered?- did-not-move finish-extra]} info reason]
  (let [db (cond
             (and @move-registered?- (seq @moving-object-ids-))
             (move/finish-move-objects db viewport-key
                                       :pointer-pos (when (and info (finish-reasons reason))
                                                      (flow/sub db ::viewport/window->board-pos viewport-key (:page-xy info))))
             (and (= :release reason) did-not-move) (did-not-move db)
             :else db)]
    (-> (if finish-extra (finish-extra db) db)
        (undo/reg-checkpoint :operation :undo/move))))

(flow/reg-event ::move-finish move-finish)

(defn move-rollback
  "Original: Uge."
  [db {:keys [viewport-key original-selection moving-object-ids- finish-extra]}]
  (let [db (-> (move/rollback db)
               (selection/set-selected-object-ids viewport-key (or (seq @moving-object-ids-) original-selection)))]
    (if finish-extra (finish-extra db) db)))

(flow/reg-event ::move-rollback move-rollback)

(defn start-move!
  "Hands the pointer to a move of the selection, for press `e`. Original: NOf."
  [vk ^js e & {:keys [duplicate? did-register-move did-not-move update-during-move finish-extra]}]
  (when (and (zero? (.-button e)) (flow/sub @flow/app-db :board.state.access/readwrite? vk))
    (let [page-xy {:x (.-pageX e) :y (.-pageY e)}
          last-info (atom (event-info e))
          ctx {:viewport-key vk
               :operation-id (random-uuid)
               :start-page-xy page-xy
               :start-pos (flow/sub @flow/app-db ::viewport/window->board-pos vk page-xy)
               :original-selection (selection/selected-object-ids @flow/app-db vk)
               :moving-object-ids- (atom nil)
               :move-registered?- (atom false)
               :duplicate-item-ids- (atom #{})
               :duplicate? duplicate?
               :did-register-move did-register-move
               :did-not-move did-not-move
               :update-during-move update-during-move
               :finish-extra finish-extra}
          registered (pointer/register-operation!
                      vk :move e
                      {:placement? (boolean duplicate?)
                       :move (fn [^js e _]
                               (when (instance? js/Element (.-target e))
                                 (let [info (event-info e)]
                                   (reset! last-info info)
                                   (flow/dispatch ::move-objects ctx info :quiet))))
                       :key (fn [^js e _]
                              (flow/dispatch ::move-objects ctx (assoc (event-info e) :page-xy (:page-xy @last-info) :buttons 1) :quiet))
                       :finish (fn [^js e {:keys [reason]}]
                                 (let [info (if (and e (#{:release :lost-release :missed-release :press} reason))
                                              (event-info e)
                                              @last-info)]
                                   (flow/dispatch ::move-finish ctx info reason)))
                       :cancel (fn [_ _] (flow/dispatch ::move-rollback ctx))})]
      (when registered
        (flow/dispatch ::auto-pan/start vk)
        (when duplicate? (flow/dispatch ::move-objects ctx (event-info e) :quiet)))))
  (.stopPropagation e))

(defn start-object-move!
  "A press on `object`: prepares selecting it and moving the selection.
  Original: QOf/POf."
  [object vk ^js e & {:keys [no-direct-selection? update-during-move finish-extra]}]
  (when-not (get-in object [:data :locked])
    (let [id (:item-id object)
          db @flow/app-db
          shift? (.-shiftKey e)
          defmod? (or (.-metaKey e) (.-ctrlKey e))
          ;; A press on a selected object, or inside a selected group (cEc),
          ;; keeps the selection.
          selected? #(flow/sub db ::selection/selected-object-id? vk %)
          select? (or shift?
                      (and (not (selected? id))
                           (not-any? selected? (group-object/group-ids (get-in db [:items (:file-id vk) :woc :items]) object))))
          [on-register on-no-move]
          (when select?
            (let [select (fn [db] (selection/select-object db vk object :multiselect? shift? :direct? defmod?))]
              (if (and no-direct-selection? (flow/sub db ::selection/selected-object-id? vk id))
                [nil select]
                [select select])))]
      (start-move! vk e :did-register-move on-register :did-not-move on-no-move
                   :update-during-move update-during-move :finish-extra finish-extra)
      (.stopPropagation e)
      (.preventDefault e))))
