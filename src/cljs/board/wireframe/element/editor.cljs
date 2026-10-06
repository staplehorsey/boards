(ns board.wireframe.element.editor
  "How a component's text is edited in place: at the component's size, and,
  for the components with several options, each option where it is drawn.
  Original: the editor's layout of a component's blocks at their :text-rect."
  (:require [board.editor.views :as editor-views]
            [board.input.state :as input]
            [board.movable.views.selection :as sel]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [board.wireframe.element.kit :as kit]
            [reagent.core :as r]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private option-types [:w-tabs :w-group :w-dropdown])

(defn- several? [object]
  (> (count (remove #(= :title (:tag %)) (vals (get-in object [:data :content])))) 1))

(doseq [t option-types]
  (defmethod editor-views/text-style t [object]
    {:font-size (kit/text-size object) :line-height (str (kit/line-height object) "px") :align :left
     :padding {:top 0 :right 0 :bottom 0 :left 0}})

  (defmethod editor-views/block-box t [object block]
    (when (several? object)
      (let [{rx :x ry :y} (get-in object [:data :rect])
            {:keys [x y width height]} (:text-rect block)]
        (when x
          {:left (- x rx) :top (- y ry) :width width :height height})))))

;; ---------------------------------------------------------------------------
;; The button that adds an option

(flow/reg-event ::add-option
                ;; An empty option after the last, edited at once. Original: the
                ;; quick-add button of M3, J3 and t_.
                (fn [db vk id]
                  (let [object (get-in db [:items (:file-id vk) :woc :items id])
                        content (get-in object [:data :content])
                        block-id (random-uuid)
                        last-idx (last (sort (keep :idx (vals content))))
                        object (-> object
                                   (assoc-in [:data :content block-id]
                                             {:tag :p :idx (str-index/key-between last-idx nil) :content []})
                                   (render/render-object (placeholder/render-context db (:file-id vk))))]
                    (-> (upd/update-object db object)
                        (undo/reg-checkpoint :operation :undo/add-option)
                        (input/set-input-object-id id vk :force? true :focus-block block-id)))))

(defn- option-quickadd
  "A small disc on the edge of the component being edited where its next
  option would go: at the right of tabs lying side by side, else under it."
  [object vk]
  (r/with-let [hover? (r/atom false)]
    (when (<sub :board.input.state/is-input-object-id? (:item-id object) vk)
    (let [{:keys [x y width height]} (get-in object [:data :rect])
          side? (and (= :w-tabs (get-in object [:data :object-type]))
                     (not= :vertical (get-in object [:data :direction])))
          dir (if side? :right :down)
          center (if side? {:x (+ x width) :y (+ y (/ height 2))} {:x (+ x (/ width 2)) :y (+ y height)})]
      [sel/overlay-button {:viewport-key vk :button-hover?- hover? :center center :icon :quickadd-plus-20
                           :pos dir :mini-pos dir :data-wc "quick-add-button"
                           :on-mouse-down (fn [^js e] (.preventDefault e) (.stopPropagation e))
                           :on-click (fn [^js e] (.stopPropagation e) (do
                                                               ;; The editor is opened anew at the new option.
                                                               (flow/dispatch-sync :board.input.state/unset-input-object-id)
                                                               (r/flush)
                                                               (flow/dispatch-sync ::add-option vk (:item-id object))))}]))))

(doseq [t option-types]
  (defmethod sel/quickadd* t [object vk] [option-quickadd object vk]))
