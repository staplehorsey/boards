(ns board.frame.state
  "Picking a frame type to place. Original: board.frame.state (Lki, Imf;
  main.js:472482-472505)."
  (:require [board.group.object.state]
            [board.group.state.upd :as group-upd]
            [board.hover.state]
            [board.input.state]
            [board.movable.state.add :as add]
            [board.object.state.default-style :as default-style]
            [board.placeholder.state :as placeholder]
            [board.resize.state.info]
            [board.selection.state]
            [board.state.access]
            [board.tool.state]
            [board.viewport.state]
            [geom.rect :as rect]
            [items.state]
            [items.state.select :as select]
            [uni.flow :as flow]))

(defn select-frame
  "Makes `frame` (a picker entry) the frame the active frame tool places, with
  a hidden placeholder of it; with nil, forgets it. Original: Lki (Gmf).
  The original also records a :toolbar-item-select usage event (AC); the
  local app sends usage events nowhere."
  [db frame & _]
  (if frame
    (let [object (default-style/with-default-style
                   db {:item-id (random-uuid) :parent-id (select/item-id db) :item-type :object
                       :data (assoc (:data frame) :object-type :frame :v 91)})]
      (-> (placeholder/update-placeholder-object db object :visible? false)
          (update :active-pri-tool assoc :no-object-select? true :cursor add/crosshair-cursor ::selected-frame frame)))
    (update db :active-pri-tool dissoc ::selected-frame)))

(flow/reg-event ::select-frame select-frame)
(flow/reg-sub ::selected-frame (fn [db] (::selected-frame (:active-pri-tool db))))

(defn- title-hit-rect
  "The part of frame `object`'s title that shows its outline when hovered:
  the label's last line, at least 48px (on screen) wide. Original: Jmf."
  [object zoom]
  (let [r (get-in object [:data :rect])
        t (get-in object [:data :text-rect])
        w (min (* 48 zoom) (:width r))
        h (* (:height t) zoom)]
    (assoc t :y (- (rect/bottom t) h) :height h :width (max w (* (:width t) zoom)))))

(flow/reg-sub ::has-children?
              ;; Original: :board.parent.state.index/has-children? (PDc).
              (fn [db {:keys [file-id]} id] (boolean (seq (group-upd/children db file-id id)))))

(flow/reg-sub ::frame-hover-outline-visible?
              ;; Original: JXh. With :selected-ok?, a selected frame is
              ;; outlined too.
              (fn [{:keys [readwrite? selected? object resizing? zoom freehand-tool? has-children? mouse-pos
                           in-active-group? selection-rect-active? text-editing?]} _vk _id & {:keys [selected-ok?]}]
                (boolean
                 (and readwrite? (not selection-rect-active?) (or selected-ok? (not selected?)) (not text-editing?)
                      (not freehand-tool?) (not resizing?) in-active-group? object (not (:deleted object))
                      mouse-pos
                      (or (rect/contains-point? (title-hit-rect object zoom) mouse-pos)
                          (and (not has-children?) (rect/contains-point? (get-in object [:data :rect]) mouse-pos))))))
              (fn [vk id & _]
                {:resizing? [:board.resize.state.info/resizing? vk]
                 :zoom [:board.viewport.state/zoom vk]
                 :freehand-tool? [:board.tool.state/active-freehand-tool?]
                 :has-children? [::has-children? vk id]
                 :mouse-pos [:board.hover.state/pointer-pos-when-hover vk id]
                 :in-active-group? [:board.group.object.state/object-in-active-group? vk id]
                 :text-editing? [:board.input.state/is-input-object-id? id vk]
                 :selection-rect-active? [:board.selection.state/selection-rect-active? vk]
                 :readwrite? [:board.state.access/readwrite? vk]
                 :selected? [:board.selection.state/selected-object-id? vk id]
                 :object [:items.state/item id]}))
