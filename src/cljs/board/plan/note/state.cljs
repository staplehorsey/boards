(ns board.plan.note.state
  "The card tool of the notes mode, and the notes it adds. Original:
  board.plan.note.state (main.js:271454-271572, 473057-473146) with the
  :note methods (main.js:442097-473178).
  A note is a board object of type :note (board.plan.note.object): its title
  is the text it shows, its description the rest of its content. The modal
  (board.plan.note.views) edits both and holds its discussion.
  Notes in stacks are in board.plan.stack.state, the stack panel's notes in
  board.plan.stack.views, the vote bubble at a note's corner in
  board.voting.session and the footer's badges in board.plan.note.canvas."
  (:require [account.state.user]
            [board.canvas.views.overlay :as overlay]
            [board.comment.state :as comment-state]
            [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [items.state :as items]
            [items.state.access]
            [board.editor.state :as editor]
            [board.editor.views :as editor-views]
            [board.group.object.state :as group-object]
            [board.guides.model :as guides]
            [clojure.string :as str]
            [board.input.state :as input]
            [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.model.default-style :as default-style]
            [board.object.render :as render]
            [board.object.state.add :as object-add]
            [board.placeholder.state :as placeholder]
            [board.plan.note.object :as object]
            [board.selection.state :as selection]
            [board.selection.views :as selection-views]
            [board.text.layout :as layout]
            [board.text.state :as text]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.undo.state :as undo]
            [board.viewport.state]
            [theme.model :as theme-model]
            [theme.model.token :as token]
            [theme.state.token]
            [theme.state]
            [uni.flow :as flow :refer [<sub]]))

(defmethod tool/pri-tool :note [k]
  {:key k :type :note :icon :obj-card-outline-20 :tooltip "Add card" :shortcut ["A"] :cursor add/crosshair-cursor
   :no-object-select? true})

(def note-colors
  "The colors the card tool offers, before the theme's custom ones. Original: $Eg."
  [:blue :whimsy-blue :dark-purple :purple :green :dark-green :brown :pale-red :red :orange :yellow])

;; ---------------------------------------------------------------------------
;; The color the tool places notes in

(flow/reg-sub ::last-color-choice ::last-color)
(flow/reg-sub ::active-color (fn [color] (or color :blue)) [::last-color-choice])

(flow/reg-sub ::tool-colors
              ;; The card tool's swatches: the colors then the theme's custom ones.
              (fn [ordered] (into note-colors (remove (set theme-model/picker-colors)) ordered))
              (fn [file-id] [:theme.state/picker-colors-ordered file-id]))

(defn set-last-color-choice "Original: Oqf." [db color] (assoc db ::last-color color))

(flow/reg-event ::set-last-color-choice set-last-color-choice)

;; ---------------------------------------------------------------------------
;; New notes

(defmethod add/new-object-data :note [_ db]
  ;; Original: Sqf, with the color Hx puts in.
  (let [user-id (flow/sub db :account.state.user/user-id)]
    (cond-> {:object-type :note
             :content (add/template-block :note #(object/content "" ""))
             :style {:color (or (::last-color db) :blue)}
             :size object/default-size
             :rect (assoc (get-in object/sizes [object/default-size :min]) :x 0 :y 0)
             :v 91}
      user-id (assoc :follower-ids #{user-id}))))

(defmethod default-style/supported-data-keys :note [_] #{:size :style})

(defn select-note-tool
  "Makes the card tool active, to place notes in `color` (the last chosen, or
  blue). Original: KZm (which also records a :toolbar-item-select usage event)."
  [db & {:keys [visible? color] :as opts}]
  (let [color (or color (::last-color db) :blue)]
    (add/select-placement-tool db :note (assoc (dissoc opts :color) :edit-object #(assoc-in % [:data :style :color] color)))))

(flow/reg-event ::select-note-tool select-note-tool)

(defn- card-in
  "A new note whose rect starts from `pos` (a point, or a partial rect)."
  [db board-id pos]
  (-> (add/new-object db {:type :note} board-id)
      (update-in [:data :rect] merge pos)))

(defn add-new-note
  "Adds a note at `pos` (its top left, or any part of its rect), selects it
  and opens it for its title. Original: irf."
  [db vk pos]
  (let [note (card-in db (:file-id vk) pos)
        id (:item-id note)
        db (-> (object-add/add-object db note)
               (selection/select-object vk note))]
    (-> (undo/reg-checkpoint db :operation :undo/add)
        (input/set-input-object-id id vk :force? true :first-edit? true :autoselect :all))))

(flow/reg-event ::add-new-note add-new-note)

(def ^:private note-gap "How far a note added beside another sits from it. Original: grf." {:x 24 :y 24})

(defn add-note-from
  "A note beside `note` (to its `:right`, else below it), of its size and
  color, opened for its title. Original: hrf."
  [db vk note direction]
  (let [{:keys [x y width height]} (get-in note [:data :rect])
        pos (if (= :right direction)
              {:x (+ x width (:x note-gap)) :y y}
              {:x x :y (+ y height (:y note-gap))})
        fresh (-> (add/new-object db {:type :note} (:file-id vk))
                  (assoc-in [:data :size] (get-in note [:data :size] object/default-size))
                  (assoc-in [:data :style :color] (object/color note))
                  (update-in [:data :rect] merge pos))
        id (:item-id fresh)
        db (-> (object-add/add-object db fresh)
               (selection/select-object vk fresh))]
    (-> (undo/reg-checkpoint db :operation :undo/add)
        (input/set-input-object-id id vk :force? true :first-edit? true :autoselect :all))))

(flow/reg-event ::add-note-from add-note-from)

;; A card is placed with a click; it opens for its title.
(defmethod add-views/edit-on-add? :note [_] true)
(defmethod add-views/resizable-width? :note [_] false)
(defmethod add-views/resizable-height? :note [_] false)

(defmethod tool-views/tool-mouse-move :note [db _ vk info] (add-views/update-placeholder-pos db vk info))
(defmethod tool-views/tool-mouse-leave :note [db _ _ _] (add-views/preadd-leave-canvas db))
(defmethod tool-views/tool-mouse-down :note [_ vk e] (add-views/start-placement! vk e))

;; ---------------------------------------------------------------------------
;; The object

(defmethod render/render-object :note [object ctx] (object/render-note object ctx))

;; A card's text size is its size.
(defmethod text/supported-text-sizes :note [_] [:xs :s :m :l0])
(defmethod text/font-size :note [o] (object/normalize-size (get-in o [:data :size] object/default-size)))
(defmethod text/set-font-size :note [o size] (assoc-in o [:data :size] (object/normalize-size size)))

;; A note in a stack has no snap points. Original: i3c :note.
(defmethod guides/object-snap-points :note [object]
  (when-not (object/in-stack? object) ((get-method guides/object-snap-points :default) object)))

;; ---------------------------------------------------------------------------
;; Editing the title

(defmethod editor/prepare-for-editing :note [object]
  ;; The editor works on the title as a paragraph; the rest waits aside.
  (-> object
      (assoc-in [:data :note-rest] (get-in object [:data :content]))
      (assoc-in [:data :content] (object/title-block object))))

(defmethod editor/on-finish-editing :note [object]
  (let [rest-content (get-in object [:data :note-rest])
        title (object/title-of (assoc-in object [:data :content] (get-in object [:data :content])))
        object (update object :data dissoc :note-rest)]
    ;; The edited paragraph is the title again, the description as it was.
    (assoc-in object [:data :content]
              (object/content (str/replace title "\n" " ")
                              (object/description-text (assoc-in object [:data :content] rest-content))
                              rest-content))))

(defmethod editor-views/text-style :note [object]
  (let [{:keys [font line pad]} (object/size-info object)]
    {:font-size font :align :left :line-height (str line "px")
     :padding {:top (:top pad) :right (:right pad) :bottom (:bottom pad) :left (:left pad)}}))

(defmethod editor-views/editor-rect :note [object]
  (object/note-rect object {:input? true}))

(defn- input-outline
  "A note being edited is drawn as an input: a white tile with the card's
  color as its border, as tall as its title is. Original: Slh."
  [vk object]
  (let [color (object/color object)
        {:keys [x y width height]} (object/note-rect object {:input? true})]
    [:g [:rect {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2) :rx 2 :ry 2 :stroke-width 2
                :stroke (<sub :theme.state.token/theme-csscol (:file-id vk) :card-bg color)
                :fill (<sub :theme.state.token/theme-csscol (:file-id vk) :card-input-bg color)}]]))

;; Original: uLg for :note.
(defmethod selection-views/object-selection* :note [vk object]
  (if (<sub :board.input.state/is-input-object-id? (:item-id object) vk)
    [input-outline vk object]
    [:g ((get-method selection-views/object-selection* :default) vk object)]))


;; A double click on empty canvas in the notes mode adds a note there, which
;; opens for its title; inside an entered group it leaves the group instead.
;; Original: seh :notes.
(defmethod overlay/canvas-double-click :notes [vk ^js e]
  (when-not (group-object/active-group-id @flow/app-db vk)
    (flow/dispatch ::add-note-at vk {:x (.-pageX e) :y (.-pageY e)})
    true))

(flow/reg-event ::add-note-at
                ;; Original: qff (with :snap?) then irf.
                (fn [db vk page-xy]
                  (let [pos (flow/sub db :board.viewport.state/window->board-pos vk page-xy)
                        note (add/new-object db {:type :note} (:file-id vk))
                        pos (add/snap-point db vk pos (:item-id note))]
                    (add-new-note db vk pos))))

;; ---------------------------------------------------------------------------
;; The note's modal: it opens over the board with the note's title,
;; description and discussion. Original: open-note-modal and its modal, which
;; the original keys by pane and reaches through the note's own route.

(flow/reg-sub ::modal ::modal)
(flow/reg-sub ::expanded-note-id (fn [modal] (:note-id modal)) [::modal])
(flow/reg-sub ::note-expanded? (fn [id] (some? id)) [::expanded-note-id])
(flow/reg-sub ::expanded-note
              (fn [children id] (some->> id (get children)))
              (fn [file-id] [:items.state/parent-children file-id]))

(flow/reg-sub ::expanded-note-editable?
              ;; Original: Xqf: the user can write the board's content.
              (fn [writable? _file-id] (boolean writable?))
              (fn [file-id] [:items.state.access/can-write-content? file-id]))

(defn open-note-modal
  "Original: Yqf."
  [db vk note-id]
  (assoc db ::modal {:file-id (:file-id vk) :note-id note-id}))

(defn close-note-modal "Original: Zqf." [db] (dissoc db ::modal))

(flow/reg-event ::open-note-modal open-note-modal)
(flow/reg-event ::close-note-modal close-note-modal)

(defn- update-note
  "Saves (f note), drawn afresh."
  [db board-id id f]
  (if-let [note (items/get-item db id)]
    (upd/update-object db (render/render-object (f note) (placeholder/render-context db board-id)))
    db))

(defn set-title [db board-id id title]
  (update-note db board-id id #(object/with-title % (str/replace title "\n" " "))))

(defn set-description [db board-id id text]
  (update-note db board-id id #(object/with-description % text)))

(defn set-description-blocks
  "The description of the note as `blocks` ([[id block] …], the rich text its
  modal's editor made); a description with no text is no description."
  [db board-id id blocks]
  (let [blank? (every? #(str/blank? (layout/block-text (val %))) blocks)
        blocks (if (and blank? (seq blocks)) (take 1 blocks) blocks)
        current (some-> (items/get-item db id) object/description-blocks)]
    (if (= (map (fn [[_ b]] (select-keys b [:tag :content])) current)
           (map (fn [[_ b]] (select-keys b [:tag :content])) blocks))
      db
      (-> (update-note db board-id id #(object/with-description-blocks % blocks))
          (undo/reg-checkpoint :operation :undo/edit-text)))))

(defn set-color
  "Colors the note, and the notes the tool places next."
  [db board-id id color]
  (-> (update-note db board-id id #(assoc-in % [:data :style :color] color))
      (set-last-color-choice color)))

(defn toggle-following [db board-id id user-id]
  (update-note db board-id id
               (fn [note] (let [fs (set (get-in note [:data :follower-ids]))]
                            (assoc-in note [:data :follower-ids] (if (contains? fs user-id) (disj fs user-id) (conj fs user-id)))))))

(defn set-following
  "Follows or unfollows the note's comments. Original: the bell."
  [db board-id id user-id follow?]
  (update-note db board-id id
               (fn [note] (update-in note [:data :follower-ids] #((if follow? conj disj) (set %) user-id)))))

(defn assign [db board-id id user-id]
  (update-note db board-id id
               (fn [note] (if user-id (assoc-in note [:data :assignee-id] user-id) (update note :data dissoc :assignee-id)))))

(flow/reg-event ::set-title set-title)
(flow/reg-event ::set-description set-description)
(flow/reg-event ::set-description-blocks set-description-blocks)
(flow/reg-event ::set-color set-color)
(flow/reg-event ::toggle-following toggle-following)
(flow/reg-event ::set-following set-following)
(flow/reg-event ::assign assign)

(defn delete-note
  "Deletes the note and closes its modal."
  [db board-id id]
  (let [db (cond-> db (items/get-item db id) (as-> d (del/delete-object d (items/get-item d id))))]
    (-> (undo/reg-checkpoint db :operation :undo/delete) close-note-modal)))

(flow/reg-event ::delete-note delete-note)

(flow/reg-sub ::threads
              (fn [children _board-id note-id]
                (vec (filter #(= note-id (get-in % [:data :attached-to-id])) (comment-state/threads-in children))))
              (fn [board-id _] [:items.state/parent-children board-id]))

(defn start-thread
  "A first comment on the note."
  [db vk note-id text]
  (-> db
      (assoc ::comment-state/open {:object-id note-id :thread-id nil :reply? false})
      (comment-state/send-comment vk text)
      (dissoc ::comment-state/open)))

(flow/reg-event ::start-thread start-thread)

(defn reply-to-thread
  "A reply to thread `thread-id` on the note."
  [db vk note-id thread-id text]
  (-> db
      (assoc ::comment-state/open {:object-id note-id :thread-id thread-id :reply? true})
      (comment-state/send-comment vk text)
      (dissoc ::comment-state/open)))

(flow/reg-event ::reply-to-thread reply-to-thread)
