(ns board.input.state
  "Which object's text is being edited, and in which viewport. A press on a
  selected text object marks it (will-set-input-object-id); its release then
  starts editing (set-input-object-id). Original: board.input.state
  (main.js:211630-211700, 443486-443580)."
  (:require [board.contextbar.state.root :as contextbar]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::input-object-id (fn [root _] (:input-object-id root)) [::root])
(flow/reg-sub ::input-active? (fn [id _] (some? id)) [::input-object-id])
(flow/reg-sub ::is-input-object-id?
              (fn [root id vk]
                (and (some? id) (= id (:input-object-id root))
                     (or (nil? vk) (= (:viewport-id vk) (:viewport-id (:viewport-key root))))))
              [::root])
(flow/reg-sub ::will-set-input-object-id?
              (fn [{:keys [will-set-input-object-id will-set-viewport-id]} id vk]
                (and (some? id) (= id will-set-input-object-id) (= will-set-viewport-id (:viewport-id vk))))
              [::root])

(defn will-set-input-object-id
  "Original: qXc."
  [db id vk]
  (update db ::root assoc :will-set-input-object-id id :will-set-viewport-id (:viewport-id vk)))

(flow/reg-event ::will-set-input-object-id will-set-input-object-id)

(defn unset-input-object-id
  "Ends editing. Finishing the object (did-finish-editing: removing an empty
  text, the edit's undo checkpoint) happens as its editor unmounts
  (:board.editor.state/teardown). Original: AM.
  TODO(port): telling collaborators the edit ended
  (:board.multiplayer.state/notify-input-object, RWc)."
  [db & {:keys [reset-first-edit?]}]
  (if (get-in db [::root :input-object-id])
    (-> (assoc db ::root {})
        (contextbar/set-first-edit? (not reset-first-edit?))
        (contextbar/set-force-suboptions? false))
    (assoc db ::root {})))

(flow/reg-event ::unset-input-object-id unset-input-object-id)

(defn set-input-object-id
  "Starts editing object `id` if a press marked it (or :force?). With
  :autoselect :all the editor starts with all of the text selected.
  Original: fV.
  TODO(port): the click position."
  [db id vk & {:keys [force? first-edit? autoselect]}]
  (if (or force? (flow/sub db ::will-set-input-object-id? id vk))
    (-> (assoc db ::root (cond-> {:input-object-id id :viewport-key vk} autoselect (assoc :autoselect autoselect)))
        (contextbar/set-first-edit? first-edit?))
    db))

(flow/reg-event ::set-input-object-id set-input-object-id)

(flow/reg-sub ::autoselect (fn [db _] (get-in db [::root :autoselect])))
