(ns editor.ref.preview.state
  "The preview card of a mentioned item: resting the pointer on a mention of
  a board or doc, on the canvas or in a doc, shows the item's preview above
  it after 400 ms; it goes when the pointer leaves the mention (unless it
  moves onto the card). Original: editor.ref.preview.state (preview-ref,
  set-preview-ref-pos) and board.editor.element.ref.preview.canvas
  (item-hover-preview, shown after 400 ms; previewable? only for files with a
  thumbnail, so folders have none).

      {::root {:pending token :preview {:item-id id :anchor {:x :y :width :height}}
               :card? bool}}"
  (:require [items.state :as items]
            [uni.flow :as flow]))

(def delay-ms 400)

;; Where the pointer is on the page, for a mention on the canvas (its hitbox
;; is in board coordinates).
(defonce pointer (atom {:x 0 :y 0}))
(defonce ^:private listening
  (when (exists? js/window)
    (.addEventListener js/window "pointermove"
                       (fn [^js e] (reset! pointer {:x (.-clientX e) :y (.-clientY e)}))
                       #js {:capture true :passive true})
    true))

(defn previewable?
  "Boards and docs. Original: previewable? (a file with a thumbnail)."
  [db item-id]
  (let [item (items/get-item db item-id)]
    (and item (= :file (:item-type item)) (not (:deleted item)) (not (get-in item [:data :removed])))))

(flow/reg-sub ::preview (fn [db] (get-in db [::root :preview])))

(defn hover
  "The pointer rests on a mention of `item-id` at `anchor` (a client rect, or
  the pointer's position when nil): its preview shows after `delay-ms`."
  [db item-id anchor]
  (if-not (previewable? db item-id)
    db
    (let [token (random-uuid)
          anchor (or anchor (let [{:keys [x y]} @pointer] {:x x :y (- y 10) :width 0 :height 20}))]
      (js/setTimeout #(flow/dispatch ::show token) delay-ms)
      (update db ::root assoc :pending {:token token :item-id item-id :anchor anchor} :leaving? false))))

(flow/reg-event ::hover hover)

(flow/reg-event ::show
                (fn [db token]
                  (let [{:keys [pending]} (::root db)]
                    (if (= token (:token pending))
                      (update db ::root assoc :preview (dissoc pending :token) :pending nil)
                      db))))

(defn leave
  "The pointer left the mention: the card goes, unless the pointer is on it."
  [db]
  (js/setTimeout #(flow/dispatch ::hide-unless-on-card) 150)
  (update db ::root assoc :pending nil :leaving? true))

(flow/reg-event ::leave leave)

(flow/reg-event ::hide-unless-on-card
                (fn [db]
                  (let [{:keys [card? leaving?]} (::root db)]
                    (if (and leaving? (not card?)) (update db ::root dissoc :preview :leaving?) db))))

(flow/reg-event ::card-enter (fn [db] (update db ::root assoc :card? true :leaving? false)))
(flow/reg-event ::card-leave (fn [db] (-> (update db ::root assoc :card? false) leave)))
(flow/reg-event ::close (fn [db] (dissoc db ::root)))
