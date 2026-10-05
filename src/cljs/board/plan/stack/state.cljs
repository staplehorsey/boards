(ns board.plan.stack.state
  "The stack tool of the card mode, and the stacks it adds. Original:
  main.js:474069 and :board.plan.stack.state/select-stack-tool, with the plus
  button's add-button-clicked (Myf, Lyf, Kyf) and the cards' grid (F1).
  A stack is a board object of type :stack; its cards are card objects with
  the stack as their :parent-object-id, in the order of their task items.
  TODO(port): moving cards between stacks and sorting them, the \"N more\"
  button and the stack panel, resizing a stack to whole rows (l7b), and the
  plus button's hover."
  (:require [account.state.user]
            [board.editor.views :as editor-views]
            [board.input.state :as input]
            [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.object.state.add :as object-add]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.plan.stack.object :as object]
            [board.plan.task.state :as task]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.text.state :as text]
            [board.undo.state :as undo]
            [items.state :as items]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :stack [k]
  {:key k :type :stack :icon :obj-stack-20 :tooltip "Add stack" :shortcut ["S"] :cursor add/crosshair-cursor
   :no-object-select? true})

(flow/reg-event ::select-stack-tool (fn [db & {:as opts}] (add/select-placement-tool db :stack opts)))

(defmethod add/new-object-data :stack [_ _]
  {:object-type :stack
   :size object/default-size
   :content (add/template-block :stack)
   :hitboxes nil
   :ref-item-deps nil
   :v 91
   :rect {:width (object/initial-width) :height (object/initial-height)}})

;; A stack is placed with a click and opens for its title.
(defmethod add-views/edit-on-add? :stack [_] true)

(defmethod tool-views/tool-mouse-move :stack [db _ vk info] (add-views/update-placeholder-pos db vk info))
(defmethod tool-views/tool-mouse-leave :stack [db _ _ _] (add-views/preadd-leave-canvas db))
(defmethod tool-views/tool-mouse-down :stack [_ vk e] (add-views/start-placement! vk e))

;; A stack's text size is its size, which is the size of its cards.
(defmethod text/supported-text-sizes :stack [_] [:xs :s :m :l0])

(defmethod text/set-font-size :stack [o size] (assoc-in o [:data :size] size))

(defmethod editor-views/theme-variant :stack [_ _] "default")

;; The title is centered and bold between the room the buttons take.
(defmethod editor-views/editor-rect :stack [object] (object/title-box object))

(defmethod editor-views/text-style :stack [_]
  {:font-size object/title-font-size :align :center :bold? true :line-height object/title-height
   :theme-name "stack-overrides" :padding {:top 0 :right 0 :bottom 0 :left 0}})

(defmethod editor-views/placeholder-text :stack [_] "Add title")

(defn cards
  "The card objects in stack `stack-id` of board `board-id`, in order. The
  order is that of their task items. Original: qyf."
  [db board-id stack-id]
  (->> (vals (items/children db board-id))
       (filter #(and (not (:deleted %)) (= stack-id (get-in % [:data :parent-object-id]))
                     (= :task (get-in % [:data :object-type]))))
       (sort-by (fn [o] (let [t (some->> (get-in o [:data :task-ref :item-id]) (items/get-item db))]
                          (or (first (get-in t [:data :order])) 0))))))

(defn layout-cards
  "Puts the cards of stack `stack-id` in its grid, one slot each in order.
  Original: F1."
  [db board-id stack-id]
  (let [stack (get-in db (items/item-path board-id stack-id))
        ctx (placeholder/render-context db board-id)]
    (reduce (fn [db [i card]]
              (if-let [r (object/card-rect stack i)]
                (let [card (-> card
                               (assoc-in [:data :rect] r)
                               (assoc-in [:data :stack-size] (object/stack-size stack)))]
                  (upd/update-object db (render/render-object card ctx)))
                db))
            db (map-indexed vector (cards db board-id stack-id)))))

(defn- empty-title? [db card]
  (let [t (some->> (get-in card [:data :task-ref :item-id]) (items/get-item db))]
    (empty? (get-in t [:data :title]))))

(defn add-card
  "Adds a card at the top of the stack, selects it and opens it for its
  title; not while the card already there is still empty and being edited.
  Original: Myf with Lyf."
  [db vk stack-id]
  (let [board-id (:file-id vk)
        stack (get-in db (items/item-path board-id stack-id))
        top (first (cards db board-id stack-id))]
    (if (or (nil? stack)
            (and top (empty-title? db top) (flow/sub db ::input/is-input-object-id? (:item-id top) vk)))
      db
      (let [size (object/stack-size stack)
            card (-> (add/new-object db {:type :task} board-id)
                     (update :data assoc :group-type :stack :stack-size size :parent-object-id stack-id)
                     (assoc-in [:data :style :color] (get-in stack [:data :card-color] :blue))
                     (assoc-in [:data :rect] (object/card-rect stack 0)))
            id (:item-id card)
            db (-> (object-add/add-object db card)
                   (task/attach-task-item board-id id :order :first)
                   (layout-cards board-id stack-id))
            added (get-in db (items/item-path board-id id))]
        (-> (selection/select-object db vk added)
            (undo/reg-checkpoint :operation :undo/add)
            (input/set-input-object-id id vk :force? true :first-edit? true))))))

(flow/reg-event ::add-button-clicked add-card)
