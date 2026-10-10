(ns board.input.state
  "Which object's text is being edited, and in which viewport. A press on a
  selected text object marks it (will-set-input-object-id); its release then
  starts editing (set-input-object-id). Original: board.input.state
  (main.js:211630-211700, 443486-443580)."
  (:require [board.multiplayer.state :as mp]
            [board.contextbar.state.root :as contextbar]
            [items.state.select]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::input-object-id (fn [root _] (:input-object-id root)) [::root])
(flow/reg-sub ::input-active? (fn [id _] (some? id)) [::input-object-id])
(flow/reg-sub ::is-input-object-id?
              (fn [root id vk]
                (and (some? id) (= id (:input-object-id root))
                     (or (nil? vk) (= (:viewport-id vk) (:viewport-id (:viewport-key root))))))
              [::root])
(flow/reg-sub ::draw-editor-canvas-content?
              ;; Original: zXc; the object being edited leaves its text to the
              ;; editor.
              (fn [{:keys [input?]} _id _vk] (not input?))
              (fn [id vk] {:input? [::is-input-object-id? id vk]}))
(flow/reg-sub ::will-set-input-object-id?
              (fn [{:keys [will-set-input-object-id will-set-viewport-id]} id vk]
                (and (some? id) (= id will-set-input-object-id) (= will-set-viewport-id (:viewport-id vk))))
              [::root])

(defn will-set-input-object-id
  "Original: qXc."
  [db id vk]
  (update db ::root assoc :will-set-input-object-id id :will-set-viewport-id (:viewport-id vk)))

(flow/reg-event ::will-set-input-object-id will-set-input-object-id)

(defn- tell-collaborators
  "Dispatches the presence update for the edited object `id` (nil: none),
  returning `db`. The original dispatches it as an event of its own, which
  the event log shows (a dispatch-next is not logged)."
  [db id]
  (flow/dispatch ::mp/notify-input-object id)
  db)

(defn unset-input-object-id
  "Ends editing. Finishing the object (did-finish-editing: removing an empty
  text, the edit's undo checkpoint) happens as its editor unmounts
  (:board.editor.state/teardown). Original: AM.
  Collaborators are told the edit ended (RWc)."
  [db & {:keys [reset-first-edit?]}]
  (if-let [id (get-in db [::root :input-object-id])]
    (-> (assoc db ::root {})
        (hooks/apply-hooks ::did-unset-input-object-id id)
        (tell-collaborators nil)
        (contextbar/set-first-edit? (not reset-first-edit?))
        (contextbar/set-force-suboptions? false))
    (assoc db ::root {})))

(flow/reg-event ::unset-input-object-id unset-input-object-id)

(defn set-input-object-id
  "Starts editing object `id` if a press marked it (or :force?), ending the
  editing of another object. The editor's focus remembers where the click
  was (:click-pos), with :autoselect :all starts with all of the text
  selected, and with :focus-block starts at the end of that block. Original: fV (with set-focus, mXc)."
  [db id vk & {:keys [force? first-edit? autoselect click-pos focus-block]}]
  (if (or force? (flow/sub db ::will-set-input-object-id? id vk))
    (let [current (get-in db [::root :input-object-id])
          db (if (and current (not= current id)) (unset-input-object-id db) db)]
      (-> (assoc db ::root {:input-object-id id :viewport-key vk
                            :focus {:click-pos click-pos :autoselect autoselect :block-id focus-block}})
          (tell-collaborators id)
          (contextbar/set-first-edit? first-edit?)
          (hooks/apply-hooks ::did-set-input-object-id id)))
    db))

(flow/reg-event ::set-input-object-id set-input-object-id)

(defn- end-editing-elsewhere
  "`db` with the edit ended unless its object is on item `item-id` (nil: none open)."
  [db item-id]
  (let [{:keys [input-object-id viewport-key]} (::root db)]
    (if (and input-object-id (not= (:file-id viewport-key) item-id))
      (unset-input-object-id db)
      db)))

;; Opening another item, or none (the inbox), ends the editing of an object on the board left
;; behind: its editor went with the board, and an edit left marked would swallow the next press
;; on that object when the board is back (and tell collaborators it is still being edited).
(hooks/add-hook :items.state.select/did-select-item-hook ::end-editing-elsewhere
                (fn [db _previous item & _] (end-editing-elsewhere db (:item-id item))))
(hooks/add-hook :items.state.select/did-clear-selection-hook ::end-editing-elsewhere
                (fn [db & _] (end-editing-elsewhere db nil)))

;; Original: kXc.
(flow/reg-sub ::focus (fn [root _] (:focus root)) [::root])

(flow/reg-sub ::autoselect (fn [db _] (get-in db [::root :focus :autoselect])))

;; The block the editor starts in, if it was told one.
(flow/reg-sub ::focus-block (fn [db _] (get-in db [::root :focus :block-id])))
