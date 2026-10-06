(ns board.attachment.upload-overlay
  "What an attachment shows while its file is still going up: a ring filling as the parts are stored,
  over its picture (images and videos, which are also dimmed) or over its type's icon (other files).
  Original: CRg with BRg and ARg (main.js:310767-310790, 310748), reading the upload states of
  app.state.images (nUb)."
  (:require [app.state.images :as images]
            [board.attachment.model :as model]
            [board.object.play-button :as play]
            [board.viewport.state]
            [items.state]
            [uni.flow :as flow :refer [<sub]]))

(flow/reg-sub ::upload-states (fn [db _] (get db ::images/uploads {})))

(flow/reg-sub ::uploading-objects
              ;; The attachment objects of the board whose files are still going up, with their progress.
              (fn [{:keys [items states]} _vk]
                (when (seq states)
                  (->> (vals items)
                       (keep (fn [o]
                               (when (and (= :attachment (get-in o [:data :object-type])) (not (get-in o [:data :deleted])))
                                 (when-let [progress (get states (:attachment-id (model/attachment o)))]
                                   {:object o :progress progress})))))))
              (fn [vk] {:items [:items.state/parent-children (:file-id vk)] :states [::upload-states]}))

(defn- ring
  "A ring of `size` filled `progress` (0 to 1) clockwise from the top, in `color`."
  [size progress color]
  (let [stroke (max 2 (/ size 10))
        r (/ (- size stroke) 2)
        c (* 2 js/Math.PI r)]
    [:svg {:width size :height size :viewBox (str "0 0 " size " " size) :style {:display "block"}}
     [:circle {:cx (/ size 2) :cy (/ size 2) :r r :fill "none" :stroke color :stroke-opacity 0.3 :stroke-width stroke}]
     [:circle {:cx (/ size 2) :cy (/ size 2) :r r :fill "none" :stroke color :stroke-width stroke :stroke-linecap "round"
               :stroke-dasharray c :stroke-dashoffset (* c (- 1 (max 0.02 (min 1 progress))))
               :transform (str "rotate(-90 " (/ size 2) " " (/ size 2) ")")}]]))

(defn- overlay [vk {:keys [object progress]}]
  (let [kind (model/kind (model/attachment object))
        rect (get-in object [:data :rect])
        ;; A file's ring sits on its icon (a square the height of the card, less its padding).
        target (case kind
                 (:image) rect
                 (:video) (play/rect object)
                 (let [d (- (:height rect) 16)] {:x (+ (:x rect) 8) :y (+ (:y rect) 8) :width d :height d}))
        {:keys [x y width height]} (<sub :board.viewport.state/board->viewport-rect vk target)
        d (min width height)]
    [:div {:data-wc "upload-progress" :aria-label (str "Uploading " (js/Math.round (* 100 progress)) "%")
           :style (cond-> {:position "absolute" :left x :top y :width width :height height :display "flex"
                           :align-items "center" :justify-content "center" :pointer-events "none"}
                    (= :image kind) (assoc :background "rgba(255,255,255,0.5)")
                    (= :video kind) (assoc :background "rgba(71,85,105,0.8)" :border-radius "50%")
                    (not (#{:image :video} kind)) (assoc :background (or (model/mime-info (:mime-type (model/attachment object)) :color) "#64748b")
                                                          :border-radius 2))}
     [ring (max 12 (* 0.6 d)) progress (if (= :image kind) "#334155" "#fff")]]))

(defn uploads
  "The progress rings of the attachments going up. Original: CRg."
  [vk]
  (let [uploading (<sub ::uploading-objects vk)]
    (when (seq uploading)
      (into [:<>]
            (for [{:keys [object] :as u} uploading]
              ^{:key (str (:item-id object))} [overlay vk u])))))
