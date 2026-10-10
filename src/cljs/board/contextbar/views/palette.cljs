(ns board.contextbar.views.palette
  "The context bar's frame and its per-object-type contents (`options*`), plus
  the controls they share: text size, formatting, block type, link, mention,
  color, author and the duplicate/comment/more buttons.
  Original: options* (f7, main.js:489258) and the components around it."
  (:require [board.attachment.access :as access]
            [board.attachment.model :as attachment-model]
            [board.attachment.state :as attachment-state]
            [board.attachment.upload :as attachment-upload]
            [board.image.state]
            [app.root.state]
            [common.attachment.views.pdf]
            [board.contextbar.freeze]
            [board.movable.state.add :as add]
            [app.contextbar.views :as contextbar-views]
            [board.canvas.views.contextmenu]
            [board.contextbar.views.assignee :as assignee]
            [board.contextbar.views.filter-selection]
            [clojure.set :as set]
            [board.connector.state]
            [board.contextbar.state]
            [board.link.object :as link]
            [board.link.state :as link-state]
            [clojure.string :as str]
            [board.contextbar.state.frame :as frame]
            [board.contextbar.views.color :as color]
            [app.context-menu.views :as context-menu]
            [ai.chat.state]
            [board.ai.state]
            [account.state.user]
            [app.api :as api]
            [board.comment.state]
            [board.plan.stack.panel-state]
            [board.plan.stack.state]
            [board.plan.task.state]
            [board.image.crop.state :as crop-state]
            [board.contextbar.views.controls :as c :refer [button divider group wide-divider]]
            [board.flowchart.tools.state]
            [board.mindmap.state]
            [board.mindmap.state.contextbar]
            [board.group.object.state]
            [board.group.state.upd]
            [board.connector.model :as connector-model]
            [board.frame.model :as frame-model]
            [board.frame.state]
            [board.layout.state :as layout-state]
            [board.object.state.align :as align]
            [board.object.model]
            [board.object.state.moving]
            [board.object.state.render]
            [app.snackbar.state]
            [board.viewport.main.state]
            [board.viewport.state]
            [board.object.state.lock]
            [board.object.state.rotate]
            [board.input.state]
            [board.object.render :as render]
            [board.selection.state]
            [board.toolbar.mode.state]
            [board.viewport.main.state]
            [board.object.state.create]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.views.multiselect :as multiselect]
            [board.toolbar.views]
            [board.undo.state :as undo]
            [board.plan.note.state]
            [board.compound.selection]
            [board.sequence-diagram.compound.combine]
            [board.sequence-diagram.compound.comment.state]
            [board.sequence-diagram.compound.state]
            [board.sequence-diagram.diagram :as diagram]
            [board.simple-note.state]
            [board.text.layout]
            [board.text.state :as text]
            [editor.core.state.upd :as editor-upd]
            [editor.core.model.nodes :as editor-nodes]
            [editor.core.views.input :as editor-input]
            [board.code.state :as code]
            [editor.code-block.state :as code-block]
            [editor.ref.plugins.search-menu.state :as search-state]
            [editor.slash.state :as slash]
            [board.editor.state :as editor-state]
            [editor.selection.dom :as selection-dom]
            [board.viewport.pan.state]
            [common.button :refer [styled-button]]
            [common.icon :refer [icon]]
            [common.segmented :refer [segmented]]
            [common.tooltip]
            [geom.rect]
            [items.state]
            [red.color]
            [red.react :as react]
            [common.elevated :refer [elevated]]
            [icon.state]
            [icon.views :as icon-views]
            [reagent.core :as r]
            [red.keyboard.views :as kb]
            [theme.model]
            [theme.model.token]
            [theme.state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; ---------------------------------------------------------------------------
;; Object updates

(defn- rendered
  "(f object & args), re-rendered so its graphics follow the change (the
  original's update-object re-renders, BMc)."
  [f ctx]
  (fn [object & args] (render/render-object (apply f object args) ctx)))

(defn update-objects!
  "Applies (f object & args) to each of `ids`, then adds an undo checkpoint.
  Original: A5."
  [ids operation f & args]
  (let [db @flow/app-db]
    (doseq [id ids
            :let [board-id (:parent-id (items.state/get-item db id))
                  ctx (placeholder/render-context db board-id)]]
      (apply flow/dispatch ::upd/update-object-f id (rendered f ctx) args)))
  (flow/dispatch ::undo/reg-checkpoint :operation operation))

(defn- remember-style!
  "The board keeps the style just chosen for the next object of the kind. Original: SU."
  [ids]
  (flow/dispatch :board.object.state.create/save-default-style-for-ids ids))

(defn- set-autosize-text [o autosize?] (assoc-in o [:data :style :autosize-text?] autosize?))
(defn- set-show-author [o show?] (assoc-in o [:data :style :show-author?] show?))

(defn- set-color
  "Original: SFg."
  [o color text-color?]
  (assoc-in o [:data :style (if text-color? :text-color :color)] color))

;; ---------------------------------------------------------------------------
;; Selection values

(flow/reg-sub ::objects
              (fn [items ids _vk] (into [] (keep items) ids))
              (fn [_ vk] [:board.contextbar.freeze/bar-children (:file-id vk)]))

(defn- single-value [xs] (let [x (first xs)] (when (every? #(= x %) (rest xs)) x)))

(defn selection-value
  "(f object) when all of `ids` agree, else nil. Original: vk over DM."
  [ids vk f]
  (single-value (map f (<sub ::objects ids vk))))

;; ---------------------------------------------------------------------------
;; The frame

(defn- track-rects!
  "Keeps the frame's rects current with the objects' rects. With :lock-x?
  (the default) the bar keeps the x and width it first got, so it doesn't
  slide sideways while a text grows. Original: lGg.
  The original re-runs when the stored items change; there typing goes to
  the editor's own state first, here straight into the object, so unchanged
  rects are skipped unless editing started or ended."
  [ids vk & {:keys [lock-x?] :or {lock-x? true}}]
  (let [first-rect (atom nil)
        last-sent (atom nil)]
    (r/track! (fn []
                ;; Not while the objects move: the bar goes away then, and working out
                ;; where it would go on the first pointer move is a stall as the drag starts.
                (when-not (<sub :board.object.state.moving/moving-objects?)
                (let [editing? (when (= 1 (count ids))
                                 (<sub :board.input.state/is-input-object-id? (first ids) vk))
                      objects (<sub ::objects ids vk)
                      raw (geom.rect/bounding-rect
                           (map #(<sub ::frame/get-contextbar-alignment-rect % vk) objects))
                      r (if (and lock-x? @first-rect) (merge raw (select-keys @first-rect [:x :width])) raw)
                      collision-rects (mapv frame/contextbar-collision-rects objects)]
                  (reset! first-rect r)
                  ;; The original re-sends when the zoom or mode, the collision rects or
                  ;; (while editing) the edited object change, not when an object
                  ;; moves or resizes otherwise. A growing text object still re-sends
                  ;; its (x-locked) rect.
                  (when (not= [(when editing? raw) collision-rects editing?] @last-sent)
                    (reset! last-sent [(when editing? raw) collision-rects editing?])
                    (flow/dispatch ::frame/set-rects {:rect r :collision-rects collision-rects}))))))))

(defn frame
  "The positioned bar holding `children`. Original: A6 / mGg."
  [{:keys [ids viewport-key aria]} & children]
  (r/with-let [tracker (track-rects! ids viewport-key)
               visible? (r/atom false)
               _ (js/setTimeout #(reset! visible? true) 0)
               ;; The first bar renders its top before its width is measured, so
               ;; the style gets top first and then left and width; later bars
               ;; start with the last width.
               placed? (r/atom (some? (flow/sub @flow/app-db ::frame/width)))
               observer (js/ResizeObserver.
                         (fn [entries] (flow/dispatch ::frame/set-width (.. (aget entries 0) -contentRect -width))))
               ;; One ref function, so a re-render doesn't observe the element anew
               ;; (which reports its width again).
               observe! (fn [el] (when el (.observe observer el)))]
    (let [pos (<sub ::frame/contextbar-pos viewport-key)
          _ (when (and pos (not @placed?)) (js/setTimeout #(reset! placed? true) 0))
          width (when @placed? (<sub ::frame/width))]
      [react/provider {:context c/context :value {:context-bar-pos pos}}
       [:div (merge {:data-wc "contextbar"
                     :class (cx "us-29a0b051 us-af8a5e27 us-6dcb5fee us-3a0e0a1b us-faac27e1 us-702cc24b us-095ad1d2 us-53606eab"
                                (if (and width @visible?) "us-f9dcf407" "us-beeaed4e")
                                (when (<sub :board.viewport.pan.state/quick-pan-mode?) "us-e2682575"))
                     :style {:left (when width (- (:x pos) (js/Math.floor (/ width 2)))) :top (:y pos) :width width}}
                    (when-let [{:keys [role label]} aria] {:role role :aria-label (some-> label name)}))
        (into [:div {:class "us-f24a24a4 us-095ad1d2"
                     :ref observe!}]
              children)]])
    (finally
      (r/dispose! tracker)
      (.disconnect observer))))

;; ---------------------------------------------------------------------------
;; Controls

(flow/reg-sub ::selected-object-with-children-count
              ;; The selected objects plus everything nested in them.
              ;; Original: M_c (:board.selection.state/selected-object-with-children-count).
              (fn [items ids _vk]
                (let [children (group-by #(get-in % [:data :parent-object-id]) (remove :deleted (vals items)))]
                  (loop [todo (vec ids) seen #{}]
                    (if-let [id (peek todo)]
                      (recur (into (pop todo) (remove seen) (map :item-id (children id))) (conj seen id))
                      (count seen)))))
              (fn [_ vk] [:items.state/parent-children (:file-id vk)]))

(defn- filter-selection-menu
  "The count button and its menu. Original: w4f."
  [ids vk n]
  (r/with-let [open? (r/atom false)]
    [contextbar-views/option-menu
     {:menu :board.contextbar.views.filter-selection/filter-selection
      :props {:viewport-key vk}
      :menu-style {:padding 0}
      :popup-visible?- open?
      :option-button-props {:icon nil :with-subopts? true :raw-contents? true}
      :option-button-content
      [[common.tooltip/tooltip (when-not @open? {:tooltip "Filter selection" :alignment :top :distance 15})
        [:div {:class "us-029cf73e us-095ad1d2 us-18c54492 us-44a0e978"}
         [icon {:icon :filter-2-20 :class (cx (css :color (v :fg-base-elevated)) (css :margin-left "-2px")) :width 20 :height 20}]
         [:div {:class "us-1c68eee1 us-845d93e7 us-3cab86ec us-6615aacd us-bf33847e us-2f32db7d"} n]]]]}]))

(defn filter-selection
  "The selected-object count, opening a menu that narrows the selection by
  type, shape or color. Original: P3."
  [ids vk]
  (let [n (<sub ::selected-object-with-children-count ids vk)]
    (when (< 1 n)
      [:<>
       [filter-selection-menu ids vk n]
       [wide-divider]])))

(def ^:private text-size-icons
  {:xs :text-xs-20 :s :text-small-20 :m :text-medium-20 :l0 :text-large-20 :l1 :text-xl-20 :l2 :text-xxl-20
   :l3 :text-3xl-20 :l4 :text-4xl-20 :l5 :text-5xl-20 :l6 :text-6xl-20 :l7 :text-7xl-20 :l8 :text-8xl-20})

(defn text-size
  "Smaller / pick / larger text size. Original: P5."
  [ids vk {:keys [autosized? on-autosize size-label] :or {size-label "text size"}}]
  (r/with-let [open? (r/atom false)]
    (let [objects (<sub ::objects ids vk)
          o (first objects)
          size (single-value (map text/font-size objects))
          mixed? (and (not autosized?) (not size))
          smallest? (= size (text/next-text-size o true (text/font-size o)))
          largest? (= size (text/next-text-size o false (text/font-size o)))]
      [:div {:class "us-4bff2973"}
       [group
        [button {:on-click #(flow/dispatch :board.text.state/change-text-size ids true)
                 :icon :minus-20 :first? true :shortcut [c/mod-key c/shift-key "-"]
                 :tooltip (str "Decrease " size-label) :disabled? smallest?}]
        [button (cond-> {:on-click #(c/toggle-on-click % open?) :with-subopts? true
                         :tooltip (when-not @open? (str "Select " size-label))
                         :icon (cond mixed? :text-mixed-40 autosized? :text-auto-40 :else (text-size-icons size))}
                  (or mixed? autosized?) (assoc :width 40))]
        [c/menu {:visible? @open?}
         (when on-autosize
           [c/menu-item {:icon :text-auto-40 :selected? autosized? :on-click on-autosize}])
         (for [s (reverse (text/supported-text-sizes o))]
           ^{:key s}
           [c/menu-item {:icon (text-size-icons s) :selected? (and (not autosized?) (= s size))
                         :on-click #(update-objects! ids :undo/set-font-size
                                                   text/set-font-size s)}])]
        [button {:on-click #(flow/dispatch :board.text.state/change-text-size ids false)
                 :icon :add-20 :last? true :shortcut [c/mod-key c/shift-key "="]
                 :tooltip (str "Increase " size-label) :disabled? largest?}]]])))

(def ^:private more-formatting
  ;; Original: BU / DU / CU for the tags of :board.text.views.format/more-formatting-tags.
  [{:mark :s :icon :text-strikethrough-20 :title "Strikethrough" :shortcut [c/mod-key c/shift-key "X"]}
   {:mark :code :icon :text-code-inline-20 :title "Code" :shortcut [c/mod-key c/shift-key "K"]}
   {:mark :highlight :icon :text-highlight-20 :title "Highlight" :shortcut [c/mod-key c/shift-key "H"]}])

(defn editing-selection
  "The open editor's selection when it edits one of `ids`."
  [ids]
  (let [cur (when-let [sel (<sub :editor.core.views.input/selection)] (merge @selection-dom/current sel))]
    (when (and cur (some #{(:object-id cur)} ids) (:anchor cur)) cur)))

(defn mark-active?
  "Whether `mark` is on: on the editor's selection while editing (or for
  what is typed next at its caret), else on all of the objects' text.
  Original: :editor.selection.state/wrapped? and :board.text.state/text-style-active?."
  [objects ids vk mark]
  (if-let [{:keys [object-id anchor focus]} (editing-selection ids)]
    ;; The db as it is now: the editor's selection (a subscription) is what changes the
    ;; answer, and reading the whole db would render the controls after every change of it.
    (let [db (flow/db-now)
          o (editor-input/object db vk object-id)]
      (boolean (and o (editor-upd/wrapped? db o mark anchor focus))))
    (text/text-style-active? objects mark)))

(defn toggle-mark!
  "Toggles `mark` on the editor's selection while editing (Original:
  :editor.core.state.upd/toggle-wrap-selection), else on all of the
  objects' text (set-text-style)."
  [ids vk mark active?]
  (if-let [{:keys [object-id edit!]} (editing-selection ids)]
    (edit! [:editor.core.state.upd/toggle-wrap-selection vk object-id mark])
    (flow/dispatch :board.text.state/set-text-style ids mark (not active?))))

(defn- format-state
  "Which marks are on, by mark: what the format controls show. Read through
  r/track, so that the controls render again when that changes, not on every
  keystroke (the editor's selection, which they read, moves with each one)."
  [ids vk]
  (let [objects (<sub ::objects ids vk)]
    (into {} (map (fn [mark] [mark (mark-active? objects ids vk mark)]))
          (into [:b :i] (map :mark) more-formatting))))

(defn format-controls
  "Bold, italic and more marks. Original: xKg."
  [ids vk]
  (r/with-let [open? (r/atom false)]
    (let [active @(r/track format-state ids vk)
          mark-button (fn [mark props]
                        (let [active? (active mark)]
                          [button (assoc props :active? active?
                                         :on-click #(toggle-mark! ids vk mark active?))]))]
      [:div {:class "us-4bff2973"}
       [group
        (mark-button :b {:icon :text-bold-20 :tooltip "Bold" :shortcut [c/mod-key "B"] :first? true})
        (mark-button :i {:icon :text-italic-20 :tooltip "Italic" :shortcut [c/mod-key "I"]})
      [:<>
       [c/subopts-toggle {:on-click #(c/toggle-on-click % open?)
                          :tooltip (when-not @open? "More formatting options")}]
       [c/menu {:center-on-overflow? true :visible? @open?}
        (doall
         (for [{:keys [mark] :as f} more-formatting
               :let [active? (active mark)]]
           ^{:key mark} [c/check-item (assoc f :selected? active?
                                             :on-click #(toggle-mark! ids vk mark active?))]))]]]])))

(def ^:private block-types
  ;; Original: YMg with e3 (icon) / k3 (title).
  [{:tag :ul :icon :text-list-unordered-20 :title "Bulleted list"}
   {:tag :ol :icon :text-list-ordered-20 :title "Numbered list"}
   {:tag :checklist :icon :text-list-checkbox-20 :title "Checklist"}])

(defn- code-language-state
  "The code language the menu shows (nil: no menu), and whether the editor's
  selection is what it is of. Read through r/track (see format-state)."
  [ids vk]
  (let [objects (<sub ::objects ids vk)
        editing (when (seq objects) (editing-selection ids))
        code-objects? (and (not editing) (seq objects) (every? code/code-object? objects))]
    {:editing? (some? editing)
     :syntax (if editing
               (let [{:keys [object-id anchor focus]} editing]
                 (some-> (editor-input/object (flow/db-now) vk object-id)
                         (code-block/selection-syntax anchor focus)))
               (when code-objects?
                 (let [ss (set (map code/syntax objects))] (if (= 1 (count ss)) (first ss) :auto))))}))

(defn code-language
  "The Syntax Highlighting menu: the language of the code block the selection is in while editing
  (and the list to pick another); with a code object merely selected, the language of all its code, set
  on all of it. Nothing for other blocks. Original: cOg with YNg."
  [ids vk]
  (r/with-let [open? (r/atom false)]
    (let [{:keys [syntax editing?]} @(r/track code-language-state ids vk)]
      (when syntax
        [:<>
         [divider]
         [:div {:class "us-4bff2973"}
          [button {:raw-contents? true :tooltip (when-not @open? "Syntax Highlighting")
                   :shortcut [c/mod-key c/shift-key "K"] :with-subopts? true :width 105
                   :on-click #(c/toggle-on-click % open?)}
           [:span {:style {:padding "0 6px" :font-size "13px" :font-weight 600 :text-align :left :width "100%"
                           :color "var(--us-fg-base-elevated-88b39708)"}}
            (code-block/title-of syntax)]]
          (when @open?
            [c/menu {:center-on-overflow? true :bottom-placement? (< (:y (<sub ::frame/contextbar-pos vk)) 300)}
             [:div {:style {:max-height "372px" :overflow-y :auto}}
              (for [[s title] code-block/languages]
                ^{:key s} [c/menu-item {:title title :selected? (= s syntax)
                                        :on-click (fn [] (reset! open? false)
                                                    (if-let [editing (when editing? (editing-selection ids))]
                                                      ((:edit! editing) [::code-block/set-syntax vk (:object-id editing) s])
                                                      (update-objects! ids :undo/set-syntax code/with-syntax s)))}])]])]]))))

(defn line-numbers-button
  "Shows or hides the line numbers of code objects. Original: nnh (v1f)."
  [ids vk]
  (let [objects (<sub ::objects ids vk)
        on? (and (seq objects) (every? code/line-numbers? objects))]
    [:div {:class "us-4bff2973"}
     [button {:icon :annotation-number-20 :tooltip "Line numbers" :active? on?
              :on-click #(update-objects! ids :undo/toggle-line-numbers code/with-line-numbers (not on?))}]]))

;; The block menu lists the block types the object type supports (YMg, the
;; JU of the object type): paragraph, headings 1-3, the lists and code.
(defn- block-menu-items
  "[tag title icon shortcut] of the block types of an object of `object-type`."
  [object-type]
  (let [supported (editor-state/supported-block-tags object-type)]
    (filterv #(and (contains? (set (:block-kinds slash/menu)) (first %)) (contains? supported (first %))) slash/kinds)))

(defn- block-type-state
  "The block type of the selection (or of all the objects' text) and the
  object type. Read through r/track (see format-state)."
  [ids vk]
  (let [objects (<sub ::objects ids vk)
        editing (editing-selection ids)]
    {:current (if-let [{:keys [object-id anchor focus]} editing]
                (some-> (editor-input/object (flow/db-now) vk object-id)
                        (editor-upd/selection-block-tag anchor focus))
                (when (seq objects) (let [tags (set (map text/block-tag objects))] (when (= 1 (count tags)) (first tags)))))
     :object-type (get-in (first objects) [:data :object-type])}))

(defn block-type
  "The list type toggle and its menu of block types. Original: ZMg."
  [ids vk]
  (r/with-let [open? (r/atom false)
               last-tag (r/atom :ul)]
    (let [{:keys [current object-type]} @(r/track block-type-state ids vk)
          items (block-menu-items object-type)
          listed? (and current (not= :p current))
          shown (if listed? current @last-tag)
          [_ title icon] (or (some #(when (= shown (first %)) %) items)
                             (some #(when (= shown (:tag %)) [(:tag %) (:title %) (:icon %)]) block-types)
                             (let [t (first block-types)] [(:tag t) (:title t) (:icon t)]))
          apply! (fn [tag]
                   (when listed? (reset! last-tag current))
                   ;; While editing, the selected blocks change.
                   (if-let [{:keys [object-id edit!]} (editing-selection ids)]
                     (edit! [:editor.core.state.upd/set-block-tag-across-selection vk object-id tag])
                     (flow/dispatch :board.text.state/set-block-tag ids tag)))]
      [:<>
       [divider]
       [:div {:class "us-4bff2973"}
        [group
         [button {:icon icon :first? true :tooltip title :active? listed?
                  :on-click #(apply! (if listed? :p shown))}]
         [c/subopts-toggle {:on-click #(c/toggle-on-click % open?)
                            :tooltip (when-not @open? "More block types")}]]
        (when @open?
          [c/menu {:center-on-overflow? true}
           (for [[tag title icon shortcut] items]
             ^{:key tag} [c/menu-item {:icon icon :title title :shortcut shortcut :selected? (= tag (or current :p))
                                       :on-click (fn [] (reset! open? false)
                                                   (when (#{:ul :ol :checklist} tag) (reset! last-tag tag))
                                                   (apply! tag))}])])]
       ;; In a code block: its language (cOg).
       [code-language ids vk]])))

;; (An object that is not being edited has its editor opened first, by link-button.)
(declare link-edit)

(defn- text-linked?
  "Whether any of `object`'s text is a link."
  [object]
  (boolean (some (fn [[_ block]]
                   (some #(some (fn [m] (= :a (editor-nodes/mark-key m))) (:marks %))
                         (editor-nodes/leaves (:content block))))
                 (get-in object [:data :content]))))

(defn- open-link-menu-when-editing!
  "Opens the editor's link menu on the object's selection once its editor is
  up (it takes a moment to mount). Original: PEd, which waits for the editor
  and then ES."
  [id]
  (let [tries (atom 0)]
    (letfn [(try! []
              (if-let [open! (some-> (editing-selection [id]) :open-link!)]
                (open!)
                (when (< (swap! tries inc) 60) (js/setTimeout try! 50))))]
      (js/setTimeout try! 50))))

(defn- link-state
  "Whether the object is being edited, and whether any of its text is a
  link. Read through r/track (see format-state)."
  [id vk]
  {:editing? (some? (editing-selection [id]))
   :linked? (text-linked? (first (<sub ::objects [id] vk)))})

(defn link-button
  "Opens the editor's link menu on its selection; outside the editor, it starts
  editing the object with all of its text selected and opens the menu on that.
  Original: zNg."
  [id vk]
  (let [{:keys [editing? linked?]} @(r/track link-state id vk)]
    [:div {:class "us-4bff2973"}
     [button {:icon :link-20 :tooltip (when-not editing? (if linked? "Edit link" "Add link"))
              :shortcut (when-not editing? [c/mod-key c/shift-key "U"]) :with-subopts? true
              :active? (and (not editing?) linked?)
              :on-click (fn [_]
                          (if editing?
                            (some-> (editing-selection [id]) :open-link! (apply []))
                            (do (flow/dispatch-sync :board.input.state/set-input-object-id id vk :force? true :autoselect :all)
                                (open-link-menu-when-editing! id))))}]]))

(defn mention-button
  "Types an @ at the selection, which opens the mention menu there; an object
  not being edited opens its editor first. Original: CNg (gZd)."
  [id vk]
  [button {:icon :at-mention-20 :tooltip "Mention" :shortcut ["@"]
           :on-click (fn [_]
                       (if-let [{:keys [edit!]} (editing-selection [id])]
                         (edit! [::search-state/type-trigger vk id "@"])
                         (do (flow/dispatch :board.input.state/set-input-object-id id vk :force? true)
                             (js/setTimeout (fn []
                                              (when-let [{:keys [edit!]} (editing-selection [id])]
                                                (edit! [::search-state/type-trigger vk id "@"])))
                                            200))))}])

(defn- swatch-fill
  "A sticky note's fill for `color` (the :sticky-fill token, light)."
  [theme color]
  (let [base (theme.model/csscol theme color)]
    (if (theme.model/custom-color? theme color) base (red.color/tint base 0.4))))

(def ^:private color-popup-id (str (gensym "color")))

(defn- text-color-value
  "The color of an object's text: its own, or the one that reads on its fill.
  Original: the value function of q$ (iDc with qHb and pHb)."
  [theme object]
  (let [style (get-in object [:data :style])
        text-color (:text-color style :default)]
    (if (and (= :default text-color) (= :fill (:deco style)))
      (if (theme.model/dark-text? theme (:color style)) :text :white)
      text-color)))

(defn- use-stable-fns
  "Hook: `props` with each function replaced by one that stays the same from
  render to render and calls the function of the latest render. A child
  given them doesn't render again when nothing else in its props changed
  (zooming moves the bar, which renders the picker: its palette of swatches
  stays as it was)."
  [props]
  (let [latest (react/use-ref nil)
        forwarders (react/use-ref nil)]
    (set! (.-current latest) props)
    (when-not (.-current forwarders) (set! (.-current forwarders) (atom {})))
    (reduce-kv (fn [m k v]
                 (if (fn? v)
                   (assoc m k (or (get @(.-current forwarders) k)
                                  (let [f (fn [& args] (apply (get (.-current latest) k) args))]
                                    (swap! (.-current forwarders) assoc k f)
                                    f)))
                   m))
               props props)))

(defn- color-picker*
  [ids vk {:keys [on-change colors fill-fn value-fn text-color? tooltip set-fn on-select]}
   {:keys [open? touched]}]
  (let [file-id (:file-id vk)
        theme (theme.model/resolve-theme (<sub :theme.state/theme file-id))
        colors (or colors (<sub :theme.state/picker-colors-ordered file-id))
        ;; Text colors show as the :text-col token (OV).
        fill-fn (or fill-fn (if text-color? #(theme.model.token/token->csscol :text-col %2 %1 :light) theme.model/csscol))
        value-fn (or value-fn
                     (if text-color?
                       #(text-color-value theme %)
                       #(get-in % [:data :style :color])))
        active (selection-value ids vk value-fn)
        ;; The palette opens away from the object: below a bar that sits below
        ;; it, and below any bar near the top edge.
        bar-y (:y (c/bar-pos))
        object-rect (<sub ::frame/contextbar-object-rect vk)
        object-top (when object-rect
                     (/ (- (:y object-rect) (:y (<sub :board.viewport.state/stage-offset vk)))
                        (<sub :board.viewport.state/zoom vk)))
        below? (or (< bar-y 125) (and object-top (> bar-y object-top)))
        snapshot (react/use-ref nil)
        style-key (if text-color? :text-color :color)]
    [:div {:class "us-4bff2973"}
     [button (use-stable-fns {:aria-label :color :tooltip (when-not @open? (or tooltip (if text-color? "Text color" "Color"))) :raw-contents? true :width 30 :with-subopts? true
                              :on-click #(c/show-popup! % open? color-popup-id :also-inside [color/context-menu-layer-id])})
      [:svg {:class "us-e2682575" :width 18 :height 18 :view-box "0 0 18 18"}
       [:circle {:cx 9 :cy 9 :r 8 :fill (fill-fn theme active) :stroke-width 1
                 :style {:stroke (if (= active :white) "rgba(0,0,0,.15)" "var(--us-border-subtle-elevated-93bac843)")}}]]]
     [color/palette (use-stable-fns {:id color-popup-id :visible? @open? :arrow-pos (if below? :top :bottom)
                                     :class "us-63afd5f5 us-e8150d53"
                                     :style (if below? {:top "43px"} {:bottom "43px"})
                                     :theme theme :colors colors :active-color active :fill-fn fill-fn :can-add? true
                                     :disabled-colors (let [object (first (<sub ::objects ids vk))]
                                                        (filter #(color/disabled-color? object text-color? %) colors))
                                     :on-close #(reset! open? false)
                                     :on-change (fn [color]
                                                  (cond
                                                    on-select (on-select ids color)
                                                    set-fn (do (update-objects! ids :undo/set-color set-fn color) (remember-style! ids))
                                                    :else (do (update-objects! ids :undo/set-color set-color color text-color?) (remember-style! ids)))
                                                  (when on-change (on-change color)))
                                     ;; The objects' colors before editing, restored when it is cancelled.
                                     :on-edit-start (fn []
                                                      (set! (.-current snapshot)
                                                            (into {} (map (juxt :item-id #(get-in % [:data :style style-key])))
                                                                  (flow/sub @flow/app-db ::objects ids vk))))
                                     :on-edit-cancel (fn []
                                                       (let [ctx (placeholder/render-context @flow/app-db file-id)]
                                                         (doseq [[id color] (when-not on-select (.-current snapshot))]
                                                           (flow/dispatch ::upd/update-object-f id (rendered set-color ctx) color text-color?)))
                                                       (set! (.-current snapshot) nil))
                                     :on-color-create (fn [base]
                                                        (flow/dispatch-sync :theme.state/add-custom-color file-id (when (theme.model/theme-color theme base) base))
                                                        (flow/sub @flow/app-db :theme.state/last-added-custom-color))
                                     :on-color-update (fn [k hsv]
                                                        (swap! touched conj k)
                                                        (flow/dispatch-sync :theme.state/set-hsv-color-for-file file-id k hsv)
                                                        (flow/dispatch :board.object.state.render/render-object-ids file-id ids))
                                     :on-color-delete (fn [k] (flow/dispatch :theme.state/delete-custom-color file-id k))
                                     :on-context-menu (fn [e color {:keys [on-edit]}]
                                                        (context-menu/show! e ::color/custom-color
                                                                            {:on-edit on-edit
                                                                             :on-delete (fn []
                                                                                          (flow/dispatch :theme.state/delete-custom-color file-id color)
                                                                                          (flow/dispatch
                                                                                           :app.snackbar.state/show-snackbar
                                                                                           {:title "Custom color deleted" :button-text "Undo" :duration 4000
                                                                                            :button-progress? true
                                                                                            :button-style {:background-color "oklch(60% 0.0289 248 / 20%)"}
                                                                                            :button-hover-style {:background-color "oklch(60% 0.0289 248 / 15%)"}
                                                                                            :on-click (fn []
                                                                                                        (flow/dispatch :app.snackbar.state/show-next-snackbar)
                                                                                                        (flow/dispatch :theme.state/restore-custom-color file-id color))}))}))})]]))

(defn color-picker
  "The color button and palette; with `:text-color?` it sets the text color.
  Original: q$ / p1f."
  [ids vk opts]
  (r/with-let [open? (r/atom false)
               touched (atom #{})
               latest-ids (atom ids)
               ;; Once the palette closes, every object using a color edited meanwhile
               ;; is rendered again. Original: the on-edit-end of RFg (jDc).
               _ (add-watch open? ::edit-end
                            (fn [_ _ _ open]
                              (when (and (not open) (seq @touched))
                                (flow/dispatch :board.object.state.render/render-objects-with-colors
                                               (:file-id vk) @touched @latest-ids)
                                (reset! touched #{}))))]
    (reset! latest-ids ids)
    [:f> color-picker* ids vk opts {:open? open? :touched touched}]
    (finally (remove-watch open? ::edit-end))))

(defn author-toggle
  "Original: eOg."
  [{:keys [on-change show-author?]}]
  [button {:on-click #(on-change (not show-author?)) :icon :author-20 :active? show-author?
           :tooltip (if show-author? "Hide author" "Show author")}])

;; The comment tool is the add-comment shortcut (board.keyboard, ctrl-alt-m). Once an
;; object has a thread the button says "View comment", so one object has one thread
;; unless comments are placed freely.
(defn- comment-buttons
  "Original: nbn. `target` is what the comment is on, the object by default."
  [id vk target]
  [:div {:class "us-095ad1d2 us-70486abe"}
   [wide-divider]
   [button {:icon :comment-outline-20 :aria-label :comment :tooltip "Add comment"
            :shortcut [c/mod-key c/alt-key "M"]
            :on-click #(flow/dispatch :board.comment.state/start-comment vk (or target id))}]])

(defn- overflow-menu
  "The More button, opening the board's context menu. Original: aJg."
  [vk]
  [contextbar-views/option-menu {:menu :board.canvas.views.contextmenu/board :props {:viewport-key vk}}])

(defn- duplicate-button
  "Original: $Fg."
  [vk]
  [button {:on-click #(multiselect/start-move! vk % :duplicate? true)
           :aria-label "Duplicate" :icon :copy-20 :tooltip "Duplicate" :shortcut [c/shift-key "Drag"]}])

(def ^:private align-rows
  "Original: jJg."
  [[{:align :align-left :icon :obj-align-left-20 :label "Align left" :shortcut [c/alt-key "A"]}
    {:align :align-center :icon :obj-align-center-20 :label "Center horizontally" :shortcut [c/alt-key "H"]}
    {:align :align-right :icon :obj-align-right-20 :label "Align right" :shortcut [c/alt-key "D"]}]
   [{:align :align-v-top :icon :obj-align-top-20 :label "Align top" :shortcut [c/alt-key "W"]}
    {:align :align-v-center :icon :obj-align-vertical-center-20 :label "Center vertically" :shortcut [c/alt-key "V"]}
    {:align :align-v-bottom :icon :obj-align-bottom-20 :label "Align bottom" :shortcut [c/alt-key "S"]}]
   [{:align :distribute-horiz :icon :obj-distribute-horz-20 :label "Distribute horizontally" :distribute? true}
    {:align :distribute-vert :icon :obj-distribute-vert-20 :label "Distribute vertically" :distribute? true}
    {:align :distribute-grid :icon :obj-distribute-grid-20 :label "Distribute grid" :distribute? true}]])

(defn- layout-buttons
  "Original: fJg (diagram mode only), bJg for each button."
  [vk ids]
  (when (= :flowchart (<sub :board.toolbar.mode.state/toolbar-mode-for vk))
    (let [disabled? (layout-state/layout-disabled? (<sub :board.selection.state/selected-objects vk))
          layout (fn [direction] #(flow/dispatch :board.layout.state/layout-objects (:file-id vk) ids direction))]
      [group
       [button {:icon :layout-diagram-auto-20 :icon-style {:transform "rotate(90deg)"} :tooltip "Lay out vertically"
                :shortcut [c/shift-key c/alt-key "V"] :disabled? disabled? :first? true
                :on-click (layout :orientation/td)}]
       [button {:icon :layout-diagram-auto-20 :tooltip "Lay out horizontally"
                :shortcut [c/shift-key c/alt-key "H"] :disabled? disabled? :last? true
                :on-click (layout :orientation/lr)}]])))

(defn- arrange-buttons
  "Group, layout and the align rows for several objects: a row keeps the
  alignments at least two (three to distribute) of the objects take part in.
  Original: lJg."
  [vk ids]
  (let [objects (<sub :board.selection.state/selected-objects vk)
        types (set (map #(get-in % [:data :object-type]) objects))
        takers (fn [align] (count (filter #(align/takes-part? % types align) objects)))
        rows (keep (fn [row]
                     (seq (filter #(<= (if (:distribute? %) 3 2) (takers (:align %))) row)))
                   align-rows)]
    [:<>
     ;; Two or more actors become one sequence diagram. Original: hJg.
     (when (<sub :board.sequence-diagram.compound.combine/can-combine-as-sd? vk)
       [:<>
        [button {:on-click #(flow/dispatch :board.sequence-diagram.compound.combine/combine-selected-as-sd vk)
                 :tooltip "Combine as Sequence Diagram" :icon :obj-sequence-diagram-20}]
        [wide-divider]])
     (when (<sub :board.group.state.upd/groupable-selected-objects vk)
       [:<>
        [button {:on-click #(flow/dispatch :board.group.state.upd/group-selected-objects vk)
                 :tooltip "Group" :shortcut [c/mod-key "G"] :icon :obj-group-20}]
        [wide-divider]])
     (when (seq rows)
       [:<>
        [layout-buttons vk ids]
        (for [[i row] (map-indexed vector rows)]
          ;; (A key on the form would not reach the vector it makes.)
          (with-meta
            (into [group]
                  (map-indexed (fn [j {:keys [align icon label shortcut]}]
                                 [button {:on-click #(flow/dispatch :board.object.state.align/align-selected-objects vk align)
                                          :tooltip label :shortcut shortcut :icon icon
                                          :first? (zero? j) :last? (= j (dec (count row)))}])
                               row))
            {:key i}))])]))

(defn more-buttons
  "Duplicate, comment and the overflow menu. Original: B6 / pbn (one object)
  and obn (several)."
  [ids vk & {:keys [separator? duplicate? comment? comment-target] :or {separator? true duplicate? true comment? true}}]
  (if (= 1 (count ids))
    [:<>
     (when separator? [wide-divider])
     (when duplicate? [duplicate-button vk])
     (when comment? [comment-buttons (first ids) vk comment-target])
     [wide-divider]
     [overflow-menu vk]]
    [:<>
     (when separator? [wide-divider])
     [arrange-buttons vk ids]
     [wide-divider]
     [overflow-menu vk]]))

;; ---------------------------------------------------------------------------
;; Shape controls

(defn- has-text? [object] (some (comp seq board.text.layout/block-text val) (get-in object [:data :content])))

(defn text-button
  "Starts editing the object's text. Original: O5."
  [ids vk]
  (let [id (when (= 1 (count ids)) (first ids))
        multiple? (< 1 (count ids))
        editing? (and id (<sub :board.input.state/is-input-object-id? id vk))
        object (when id (first (<sub ::objects ids vk)))]
    [button {:on-click (fn []
                         (flow/dispatch :board.contextbar.state/set-force-suboptions? true)
                         (when (and id (not editing?))
                           (flow/dispatch :board.viewport.main.state/scroll-object-into-view object :text-rect? true)
                           (flow/dispatch :board.input.state/set-input-object-id id vk :force? true :autoselect :all)))
             :icon :obj-text-20
             :tooltip (cond (or editing? multiple?) "Text options"
                            (and object (not (has-text? object))) "Add text"
                            :else "Edit text")
             :shortcut (when (and (not editing?) (not multiple?)) ["Enter"])}]))

;; Original: TEg (board.object.state.upd/update-object-attrs): sets values at
;; paths of object `id`, saving (and re-rendering) it if any changed.
(flow/reg-event :board.object.state.upd/update-object-attrs
                (fn [db id & path-values]
                  (let [o (items.state/get-item db id)
                        o' (reduce (fn [o [path value]] (assoc-in o path value)) o (partition 2 path-values))]
                    (if (and o (not= o o'))
                      (upd/update-object db (render/render-object o' (placeholder/render-context db (:parent-id o))))
                      db))))

(defn- set-object-values!
  "Sets `path` to `value` on each of `ids`, then adds an undo checkpoint.
  Original: B5."
  [ids path value]
  (doseq [id ids] (flow/dispatch :board.object.state.upd/update-object-attrs id path value))
  (flow/dispatch ::undo/reg-checkpoint))

(def ^:private picker-shapes
  "The shapes the picker offers: those that aren't special. Original: SKg."
  (keep (fn [[t info]] (when-not (:special? info) t)) board.flowchart.tools.state/shape-tools))

(defn- shape-picker
  "The grid of shapes. Original: TKg."
  [{:keys [selected-shape-type angle on-click bottom-placement? shapes]}]
  (let [shapes (or shapes picker-shapes)
        cols (min 4 (count shapes))]
    [c/popover {:visible? true :arrow-pos (if bottom-placement? :top :bottom)
                :class (cx (if bottom-placement? "us-bc7feefa" "us-edfd5303") "us-63afd5f5 us-e8150d53")}
     [:div {:class "us-095ad1d2 us-1599eff6 us-8153fe30 us-2a093bc4" :style {:width (+ 12 (* 30 cols))}}
      (for [t shapes
            :let [selected? (= t selected-shape-type)]]
        ^{:key t}
        [c/grid-item {:selected? selected? :size 30 :on-mouse-down (when on-click #(on-click t %))}
         ;; Original: QKg.
         [:svg {:width 24 :height 24 :class (cx "us-697757cf" (if selected? "us-79b3c251" "us-bf33847e"))
                :style (when (board.flowchart.tools.state/rotatable? t) {:transform (str "rotate(" angle "deg)")})}
          [board.toolbar.views/shape-icon {:shape-type t :color "currentColor"}]]])]]))

(defn change-shape-button
  "The shape button and its picker, offering `:shapes` (default: all that
  aren't special). Original: wbn."
  [ids vk & {:keys [shapes]}]
  (r/with-let [open? (r/atom false)]
    (let [pos (c/bar-pos)
          objects (<sub ::objects ids vk)
          common (fn [k] (let [vs (set (map #(get-in % [:data k]) objects))] (when (= 1 (count vs)) (first vs))))]
      [:div {:class "us-4bff2973"}
       [button {:on-click #(c/toggle-on-click % open?) :icon :shapes-outlined-20 :with-subopts? true
                :tooltip (when-not @open? "Change shape")}]
       (when @open?
         [shape-picker {:selected-shape-type (common :shape-type)
                        :shapes shapes
                        :angle (or (common :angle) 0)
                        :on-click (fn [t e]
                                    (set-object-values! ids [:data :shape-type] t)
                                    (.preventDefault e))
                        :bottom-placement? (< (:y pos) 165)}])])))

(defn- deco
  "Original: gx (default deco :outline, Cwb)."
  [o]
  (get-in o [:data :style :deco] :outline))
(defn- no-fill? [o] (boolean (get-in o [:data :style :no-fill?])))

(defn deco-controls
  "Fill / outline / dash, and transparent. Original: lbn (cGg, dGg, fGg, iGg)."
  [ids vk {:keys [on-change]}]
  (let [objects (<sub ::objects ids vk)
        all-deco? (fn [d] (and (seq objects) (every? #(= d (deco %)) objects)))
        no-fill (and (seq objects) (every? no-fill? objects))
        set-deco! (fn [d]
                    (when on-change (on-change :deco d))
                    (update-objects! ids :undo/set-deco assoc-in [:data :style :deco] d)
                    (remember-style! ids))]
    [:div {:class "us-095ad1d2"}
     [group
      [button {:icon :obj-square-fill-20 :tooltip "Fill" :active? (all-deco? :fill) :first? true :on-click #(set-deco! :fill)}]
      [button {:icon (if no-fill :obj-style-solid-20 :obj-style-transparent-20) :tooltip "Outline"
               :active? (all-deco? :outline) :on-click #(set-deco! :outline)}]
      [button {:icon (if no-fill :obj-style-dashed-20 :obj-style-transparent-dashed-20) :tooltip "Dash"
               :active? (all-deco? :dashes) :last? true :on-click #(set-deco! (when-not (all-deco? :dashes) :dashes))}]]
     [button {:icon :obj-fill-transparent-20 :tooltip "Transparent" :active? no-fill
              :class (css :margin "0 5px")
              :on-click (fn []
                          (when on-change (on-change :no-fill? (not no-fill)))
                          (update-objects! ids :undo/toggle-fill assoc-in [:data :style :no-fill?] (not no-fill)))}]]))

;; ---------------------------------------------------------------------------
;; Connector controls

(defn- connector-stroke-controls
  "Thin / dashed / thick. Original: boh (dGg, fGg, cGg with line icons)."
  [ids vk]
  (let [objects (<sub ::objects ids vk)
        all-deco? (fn [d] (and (seq objects) (every? #(= d (deco %)) objects)))
        set-deco! (fn [d] (update-objects! ids :undo/set-deco assoc-in [:data :style :deco] d))]
    [group
     [button {:icon :line-thin-20 :tooltip "Outline" :active? (all-deco? :outline) :first? true :on-click #(set-deco! :outline)}]
     [button {:icon :line-dashed-20 :tooltip "Dash" :active? (all-deco? :dashes)
              :on-click #(set-deco! (when-not (all-deco? :dashes) :dashes))}]
     [button {:icon :line-thick-20 :tooltip "Fill" :active? (all-deco? :fill) :last? true :on-click #(set-deco! :fill)}]]))

(def ^:private endpoint-icons
  ;; Original: Nnh.
  {:circle :line-endcap-circle-20 :diamond :line-endcap-diamond-20 :fork :line-endcap-fork-20
   :one-many :connector-endcap-one-many-20 :one-one :connector-endcap-one-20
   :zero-many :connector-endcap-zero-many-20 :zero-one :connector-endcap-zero-one-20
   :arrow :line-endcap-arrow-20})

(def ^:private endpoint-names
  "Original: Rnh."
  {:one-many "One or many" :one-one "One" :zero-many "Zero or many" :zero-one "Zero or one"
   :circle "Circle" :diamond "Diamond" :fork "Fork" :arrow "Arrow"})

(defonce ^:private endpoint-tooltip-id (str (gensym "G__")))

(defn- endpoint-menu
  "The endpoint styles, in the original's order. Original: Snh (in jgf)."
  [{:keys [active-endpoint bottom-placement? to? change-fn]}]
  [c/popover {:visible? true :arrow-pos (if bottom-placement? :top :bottom)
              :class (cx "us-c9dc9209 us-49f0d08a" (if bottom-placement? "us-bc7feefa" "us-edfd5303"))}
   [:div {:class "us-095ad1d2 us-79e5b02a"}
    [:div {:class "us-095ad1d2 us-8153fe30 us-2082a8b9" :data-tooltip-id endpoint-tooltip-id}
     (for [e [:zero-one :one-one :zero-many :one-many :arrow :circle :diamond :fork]
           :let [selected? (= e active-endpoint)]]
       ^{:key e}
       [common.tooltip/tooltip {:tooltip (endpoint-names e) :alignment (if bottom-placement? :bottom :top) :distance 10
                                :data-tooltip-id endpoint-tooltip-id :arrow-size nil}
        [c/grid-item {:selected? selected? :size 30 :on-click (fn [ev] (change-fn e) (.stopPropagation ev))}
         [icon {:icon (endpoint-icons e) :width 24 :height 24
                :style {:color (if selected? "var(--us-fg-on-color-31249f46)" "var(--us-fg-base-elevated-88b39708)")
                        :transform (when-not to? "rotate(180deg)")}}]]])]]])

(defn- endpoint-control
  "Toggles an end's endpoint; its ⋮ opens the styles. Original: Wnh."
  [ids vk to?]
  (r/with-let [open? (r/atom false) last-style (atom :arrow)]
    (let [k (if to? :to-endpoint :from-endpoint)
          styles (map #(get-in % [:data k]) (<sub ::objects ids vk))
          style (single-value styles)
          _ (when style (reset! last-style style))
          active? (boolean (some some? styles))
          pos (c/bar-pos)]
      [:div {:class "us-4bff2973"}
       [group
        [button {:on-click #(update-objects! ids :undo/toggle-endpoint assoc-in [:data k] (when-not active? @last-style))
                 :icon (get endpoint-icons (or style @last-style) :line-endcap-arrow-20)
                 :icon-style (when-not to? {:transform "rotate(180deg)"})
                 :active? active? :first? true
                 :tooltip (if to? "To endpoint" "From endpoint")}]
        [c/subopts-toggle {:on-click #(do (c/toggle-on-click % open?) (c/prevent-default %))}]
        (when @open?
          [endpoint-menu {:active-endpoint style :bottom-placement? (< (:y pos) 100) :to? to?
                          :change-fn #(update-objects! ids :undo/change-endpoint assoc-in [:data k] %)}])]])))

(defn- swap-endpoints!
  "Original: PEg with r6b."
  [ids]
  (update-objects! ids :undo/swap-endpoints
                   (fn [o] (update o :data (fn [d] (assoc d :from-endpoint (:to-endpoint d) :to-endpoint (:from-endpoint d)))))))

(defn- swap-endpoints-button
  "Original: doh."
  [ids]
  [button {:tooltip "Swap endpoints" :on-click #(swap-endpoints! ids) :raw-contents? true
           :class (css :margin-left "-2px" :margin-right "-2px" :padding-inline "2px" :color (v :fg-subtler-elevated))}
   [:svg {:width "11" :height "28" :view-box "0 0 11 28" :fill "none" :xmlns "http://www.w3.org/2000/svg"}
    [:path {:fill-rule "evenodd" :clip-rule "evenodd" :fill "currentColor"
            :d "M10.6989 14.3345L7.37161 18.0315C7.06507 18.3721 6.49997 18.1553 6.49997 17.697V10.303C6.49997 9.84473 7.06507 9.62788 7.37161 9.96849L10.6989 13.6655C10.8701 13.8557 10.8701 14.1443 10.6989 14.3345ZM0.301021 13.6656L3.62832 9.96853C3.93487 9.62792 4.49997 9.84476 4.49997 10.303V17.697C4.49997 18.1553 3.93487 18.3721 3.62833 18.0315L0.301023 14.3345C0.129885 14.1444 0.129884 13.8557 0.301021 13.6656Z"}]]])

(defn- elbow-button
  "Original: $nh."
  [ids vk]
  (let [elbow? (selection-value ids vk #(= :elbow (get-in % [:data :connector-type])))]
    [button {:icon :line-elbow-20 :active? elbow? :tooltip "Elbow"
             :on-click #(update-objects! ids :undo/set-connector-type assoc-in [:data :connector-type] (if elbow? :straight :elbow))}]))

(defn- add-like-this-button
  "Original: coh."
  [id]
  [button {:icon :copy-20 :tooltip "Add like this" :on-click #(flow/dispatch :board.connector.state/add-like-this id)}])

;; ---------------------------------------------------------------------------
;; Section controls

(defn rename-button
  "Renames through the object's title editor, after scrolling its text rect
  into view. Original: knh."
  [id vk & {:keys [shortcut]}]
  (let [editing? (<sub :board.input.state/is-input-object-id? id vk)
        object (first (<sub ::objects [id] vk))]
    [button {:on-click (fn []
                         (if editing?
                           (flow/dispatch :board.input.state/unset-input-object-id)
                           (do
                             (flow/dispatch :board.viewport.state/scroll-object-into-view vk object :text-rect? true)
                             (flow/dispatch :board.input.state/set-input-object-id id vk :force? true :autoselect :all))))
             :disabled? (not (board.object.model/supports-text? object))
             :active? editing? :icon :rename-20 :tooltip (if editing? "Finish renaming" "Rename")
             :shortcut (cond editing? ["Esc"] shortcut shortcut :else ["Enter"])}]))

(defn- frame-deco [o] (get-in o [:data :style :deco] :fill))

(defn frame-deco-controls
  "Fill / outline for sections. Original: vch."
  [ids vk]
  (let [d (selection-value ids vk frame-deco)
        set-deco! (fn [deco swap-from swap-to]
                    (update-objects! ids :undo/set-deco
                                     (fn [o] (cond-> (assoc-in o [:data :style :deco] deco)
                                               (= swap-from (get-in o [:data :style :color]))
                                               (assoc-in [:data :style :color] swap-to)))))]
    [group
     [button {:icon :obj-square-fill-20 :tooltip "Fill" :first? true :active? (= d :fill)
              :on-click #(set-deco! :fill :light-gray :white)}]
     [button {:icon :obj-square-outline-20 :tooltip "Outline" :last? true :active? (= d :outline)
              :on-click #(set-deco! :outline :white :light-gray)}]]))

(defn clip-button
  "Original: ych."
  [ids vk]
  (let [clip? (selection-value ids vk #(boolean (get-in % [:data :clip-content])))]
    [button {:icon :frame-clip-20 :tooltip "Clip content" :active? clip?
             :on-click #(update-objects! ids :undo/toggle-clip assoc-in [:data :clip-content] (not clip?))}]))

;; ---------------------------------------------------------------------------
;; Mind map controls

(defn- mindmap-style
  "A style key, or the inherited one. Original: iFc."
  [o k]
  (or (get-in o [:data :style k]) (get-in o [:data :inherited-style k])))

(defn- option-group
  "One button per option, the current one active. Original: G0g."
  [ids vk k options button-props]
  (let [current (selection-value ids vk #(mindmap-style % k))]
    (into [group]
          (for [o options]
            ^{:key o} [button (merge {:first? (= o (first options)) :last? (= o (last options)) :active? (= o current)}
                                     (button-props o))]))))

(defn- mindmap-branch-controls
  "A branch's line: solid or dashed. Original: R0g."
  [ids vk]
  [option-group ids vk :deco [:outline :dashes]
   (fn [deco]
     {:tooltip (case deco :outline "Outline" :dashes "Dash")
      :icon (case deco :outline :line-thin-20 :dashes :line-dashed-20)
      :on-click #(set-object-values! ids [:data :style :deco] deco)})])

(defn- mindmap-layout-controls
  "Horizontal / vertical. Original: N0g."
  [ids vk]
  (let [lines (selection-value ids vk #(mindmap-style % :lines))]
    [option-group ids vk :layout [:horizontal :vertical]
     (fn [layout]
       {:tooltip (str/capitalize (name layout))
        :icon (case [layout (if (= lines :angular) :angular :curvy)]
                [:horizontal :angular] :obj-mind-map-horz-elbow-20
                [:horizontal :curvy] :obj-mind-map-horz-curvy-20
                [:vertical :angular] :obj-mind-map-vert-elbow-20
                [:vertical :curvy] :obj-mind-map-vert-curvy-20)
        :on-click #(doseq [id ids] (flow/dispatch :board.mindmap.state/set-layout id layout))})]))

(defn- mindmap-lines-controls
  "Curvy / angular branches. Original: Q0g."
  [ids vk]
  [option-group ids vk :lines [:curvy :angular]
   (fn [lines]
     {:tooltip (str/capitalize (name lines))
      :icon (case lines :curvy :obj-mind-map-connector-curvy-20 :angular :obj-mind-map-connector-elbow-20)
      :on-click #(set-object-values! ids [:data :style :lines] lines)})])

(def ^:private sparkle-path
  "M0 6C-0.265216 6 -0.51957 5.89464 -0.707107 5.70711C-0.894643 5.51957 -1 5.26522 -1 5C-1 3.93913 -1.42143 2.92172 -2.17157 2.17157C-2.92172 1.42143 -3.93913 1 -5 1C-5.26522 1 -5.51957 0.894643 -5.70711 0.707107C-5.89464 0.51957 -6 0.265216 -6 0C-6 -0.265216 -5.89464 -0.51957 -5.70711 -0.707107C-5.51957 -0.894643 -5.26522 -1 -5 -1C-3.93913 -1 -2.92172 -1.42143 -2.17157 -2.17157C-1.42143 -2.92172 -1 -3.93913 -1 -5C-1 -5.26522 -0.894643 -5.51957 -0.707107 -5.70711C-0.51957 -5.89464 -0.265216 -6 0 -6C0.265216 -6 0.51957 -5.89464 0.707107 -5.70711C0.894643 -5.51957 1 -5.26522 1 -5C1 -3.93913 1.42143 -2.92172 2.17157 -2.17157C2.92172 -1.42143 3.93913 -1 5 -1C5.26522 -1 5.51957 -0.894643 5.70711 -0.707107C5.89464 -0.51957 6 -0.265216 6 0C6 0.265216 5.89464 0.51957 5.70711 0.707107C5.51957 0.894643 5.26522 1 5 1C3.93913 1 2.92172 1.42143 2.17157 2.17157C1.42143 2.92172 1 3.93913 1 5C1 5.26522 0.894643 5.51957 0.707107 5.70711C0.51957 5.89464 0.265216 6 0 6Z")

(defn- sparkles
  "Original: W_g / V_g."
  []
  [:svg {:width 28 :height 28 :fill "currentColor" :class (css :position :relative :z-index 1)}
   [:g {:transform "translate(19 9)"} [:path {:d sparkle-path :class "us-47517336"}]]
   [:g {:transform "translate(12 16)"} [:path {:d sparkle-path}]]])

;; Generating ideas with AI (a0g): on when the server has AI (board.ai.state).
;; Without, with a server, it opens the agent's panel, which says how to turn
;; AI on; locally it shows disabled as in the original without AI credits.
(defn- generate-ideas-button
  "Original: c0g."
  [id vk]
  (let [available? (<sub :board.ai.state/available?)
        setup? (and (not available?) (<sub :ai.chat.state/available?))
        busy? (<sub :board.ai.state/generating?)]
    [:div {:class "us-4bff2973"}
     [button (merge {:raw-contents? true :class (cx (css :overflow :hidden) (css :color (v :fg-base-elevated)))}
                    (cond
                      available?
                      {:tooltip (if busy? "Generating ideas…" "Generate ideas") :disabled? busy? :data-wc :generate-ideas
                       :on-click #(flow/dispatch :board.ai.state/generate-ideas vk id)}
                      setup?
                      {:tooltip "Set up AI to generate ideas" :data-wc :generate-ideas
                       :on-click #(flow/dispatch :ai.chat.state/set-open true)}
                      :else
                      {:tooltip "You’ve used all of your AI credits." :force-tooltip? true :disabled? true}))
      [sparkles]]]))

;; ---------------------------------------------------------------------------
;; Icons

(def ^:private icon-picker-appearance
  "The context bar icon picker's look on boards. Original: CJg (over tbn)."
  {:icon-vert-spacing 2
   :deco-selection-class (css :margin-block "8px" :margin-right "8px")
   :icon-size 28
   :icon-horiz-spacing 2
   :set-class (css :padding-block "2px" :padding-inline "4px" :line-height "20px")
   :popup-height 286
   :selected-set-x-class (css :left "-1px" :top "-1px")
   :cols 5
   :search-field-class (cx "us-e5736bec" (css :font-size "14px" :padding "12px" :height "40px" :line-height "18px"))
   :sets-class (cx "us-e5736bec" (css :padding-block "6px" :padding-inline "2px"))
   :icon-padding 4
   :focused-icon-class (css :box-shadow "inset 0 0 0 2px var(--border-focus-elevated)")
   :selected-set-class (cx (cx "us-e5736bec" (css :line-height "20px" :padding-block "2px" :padding-inline "4px"
                                                  :margin-top "8px" :margin-inline "8px"))
                           (css :background-color (v :bg-accent-purple)))
   :focused-set-class (css :background-color (v :bg-accent-purple) :color (v :fg-on-color))
   :focused-icon-color "currentColor"})

(def ^:private icon-popup-id "Original: tJg." (str (gensym "icon-popup")))

(defn- icon-popup
  "Original: uJg."
  [{:keys [class style appearance] :as props}]
  (let [appearance (assoc appearance :inner-radius 9)]
    [c/popover {:size :medium :id icon-popup-id
                :class (cx (css :position :absolute :padding 0) class)
                :style (merge {:height (or (:popup-height appearance) 286)} style)}
     ;; (The original's menu box is elevated.)
     [elevated {} [icon-views/picker (assoc props :appearance appearance)]]]))

(defn- add-icon-button*
  "The button and its popup. `on-select` gets the picked icon's name. Original: EJg (and vJg, its shift-x key)."
  [{:keys [selected-icon-names default-search default-search-ignore default-icons deco show-deco? no-shortcut?
           on-show on-select footer]}
   open?]
  (let [bottom-placement? (< (:y (c/bar-pos)) 300)
        open! (fn [e]
                (let [word (some-> default-search (str/split #" ") first str/lower-case not-empty)
                      word (when-not (contains? (set default-search-ignore) word) word)]
                  (flow/dispatch-sync :icon.state/reset-tool :icon-picker/contextbar
                                      :selected-icon-names selected-icon-names :deco deco :default-icons default-icons
                                      :max-recent-icons 6 :default-search word))
                (c/show-popup! e open? icon-popup-id :on-show on-show))]
    [:div {:class "us-4bff2973"}
     (when-not no-shortcut?
       [kb/bindings {"shift-x" (fn [] (when-not (flow/sub @flow/app-db :board.input.state/input-active?)
                                        (open! (js/Event. "click"))
                                        true))}])
     [button {:on-click open! :icon :icons-20 :data-wc "add-icon-option" :with-subopts? true
              :shortcut (when-not (or no-shortcut? @open?) [c/shift-key "X"])
              :tooltip (when-not @open? (if (seq selected-icon-names) "Change icon" "Add icon"))}]
     (when @open?
       [icon-popup {:instance-id :icon-picker/contextbar
                    :class (cx (css :left "-22px") (if bottom-placement? (css :top "43px") (css :bottom "43px")))
                    :appearance (assoc icon-picker-appearance :icon-deco? show-deco?)
                    :on-select (fn [icon-name & _]
                                 (reset! open? false)
                                 (on-select icon-name))
                    :on-cancel #(reset! open? false)
                    :footer (when footer (conj footer :popup-visible?- open?))}])]))

(defn- icon-name-of [object] (get-in object [:data :icon-name]))

(defn- block-icon-names
  "The icons of the blocks `block-ids` (the tabs of tabs, say) of `objects`."
  [objects block-ids]
  (for [o objects, bid block-ids :let [n (get-in o [:data :content bid :icon-name])] :when n] n))

(defn object-text
  "The text of the one selected object, which the icon picker starts its search with; nil with
  several. Original: kUg (the text of the object, wD)."
  [ids]
  (when (= 1 (count ids))
    (some-> (items.state/get-item @flow/app-db (first ids)) render/text-of not-empty)))

(defn- caption-of-icon
  "An icon object's text, which follows the library's description of its icon. Original: wD."
  [object]
  (let [text (render/text-of object)]
    (when-not (str/blank? text) text)))

(defn pick-icon!
  "Puts icon `icon-name` on each of `ids`: its :icon-name, the search that found it and, when the
  bar offers it, the deco the picker was in (under :icon-deco on those that keep their deco for
  something else). An icon object whose caption was its icon's description takes the new icon's
  description (a caption with a size) in its place. Original: S0g's pick with zKg."
  [ids icon-name {:keys [show-deco? use-icon-deco-key? block-ids]}]
  (let [db @flow/app-db
        search (flow/sub db :icon.state/search-query :icon-picker/contextbar)
        deco (flow/sub db :icon.state/icon-deco :icon-picker/contextbar)
        description (flow/sub db :icon.state/description icon-name)]
    (flow/dispatch :icon.state/add-recent-icon icon-name)
    (update-objects!
     ids :undo/set-icon
     (fn [o]
       (let [old-description (flow/sub db :icon.state/description (icon-name-of o))
             caption (caption-of-icon o)
             follow? (and (= :icon (render/object-type o))
                          (or (= old-description caption) (and (nil? old-description) (nil? caption))))]
         (cond-> (if (seq block-ids)
                   ;; The icon of some of the blocks (tabs) of the object.
                   (reduce #(assoc-in %1 [:data :content %2 :icon-name] icon-name) o block-ids)
                   (-> o
                       (assoc-in [:data :icon-name] icon-name)
                       (assoc-in [:data :search] search)))
           show-deco? (assoc-in [:data :style (if use-icon-deco-key? :icon-deco :deco)] deco)
           follow? (-> (assoc-in [:data :content] (add/block description))
                       (assoc-in [:data :style :font-size] (if description :s :m)))))))))

(defn placement-menu
  "Where an icon sits next to the text: left or right. Original: GJg."
  [placement on-change]
  [segmented {:options [{:label "L" :value :left :props {:data-wc "icon-placement-left" :aria-label "Icon left"}}
                        {:label "R" :value :right :props {:data-wc "icon-placement-right" :aria-label "Icon right"}}]
              :value placement :allow-none? true :variant :primary :tint :blue :size :xs :elevated? true
              :on-change on-change
              :class (cx "us-a6aa62a9" (css :width "64px") (css "&>button" {:padding-block 0}))}])

(defn icon-footer
  "The bottom of the icon popup: where the icon is next to the text (`placement-menu` replaces
  the left and right choice) and a button to remove the icon. Original: U0g and vbn, with OJg."
  [ids & {:keys [popup-visible?- hide-placement? placement-menu-view block-ids
                 on-placement on-remove placement show-remove? override?]}]
  (let [vk (flow/sub @flow/app-db :board.viewport.main.state/selected-file-viewport-key)
        objects (<sub ::objects ids vk)
        ;; `override?`: the icon is not the object's own (a table's cells have theirs); the
        ;; caller says where it sits, whether to offer removing it and how.
        placement (if override? placement (single-value (map #(get-in % [:data :icon-placement]) objects)))
        show-remove? (boolean (if override?
                                show-remove?
                                (if (seq block-ids) (seq (block-icon-names objects block-ids)) (some icon-name-of objects))))
        show-placement? (not hide-placement?)]
    (when (or show-placement? show-remove?)
      [:div {:class (cx (css :background-color (v :bg-menu-elevated) :padding-block "10px" :padding-inline "12px"
                             :display :flex :justify-content :space-between :flex-shrink 0)
                        (css :box-shadow "inset 0 1px 0 0 var(--border-subtle-elevated)"))}
       (when show-placement?
         (or placement-menu-view
             [placement-menu placement (or on-placement #(update-objects! ids :undo/set-icon-placement assoc-in [:data :icon-placement] %))]))
       (when show-remove?
         [styled-button {:variant :flat :size :xs
                        :on-click (fn []
                                    (if on-remove
                                      (on-remove)
                                      (update-objects! ids :undo/remove-icon
                                                       (fn [o] (if (seq block-ids)
                                                                 (reduce #(assoc-in %1 [:data :content %2 :icon-name] nil) o block-ids)
                                                                 (assoc-in o [:data :icon-name] nil)))))
                                    (when popup-visible?- (reset! popup-visible?- false)))}
          "Remove"])])))

(defn add-icon-button
  "Adds an icon to the selected objects (or changes theirs). `:footer` is the popup's footer, with
  `:popup-visible?-` conj'd on, e.g. `[icon-footer ids]`. Original: S0g (EJg)."
  [ids & {:keys [show-deco? use-icon-deco-key? default-search default-search-ignore default-icons footer block-ids
                 icon-names on-pick]
          :or {show-deco? true} :as opts}]
  (r/with-let [open? (r/atom false)]
    (let [vk (flow/sub @flow/app-db :board.viewport.main.state/selected-file-viewport-key)
          objects (<sub ::objects ids vk)
          deco-of (if use-icon-deco-key? #(get-in % [:data :style :icon-deco]) #(get-in % [:data :style :deco]))
          deco (if show-deco? (single-value (map deco-of objects)) :fill)]
      [:f> add-icon-button* {:selected-icon-names (or icon-names (if (seq block-ids) (block-icon-names objects block-ids) (remove nil? (map icon-name-of objects))))
                             :default-search default-search :default-search-ignore default-search-ignore
                             :default-icons default-icons :footer footer
                             :deco deco :show-deco? show-deco?
                             :on-select (or on-pick #(pick-icon! ids % opts))}
       open?])))

(defn rotate-button
  "A quarter turn (board.object.state.rotate). Original: bGg."
  [_ids vk]
  [button {:on-click #(flow/dispatch :board.object.state.rotate/rotate vk) :icon :rotate-right-20 :tooltip "Rotate"}])

;; ---------------------------------------------------------------------------
;; Text controls

(defmulti default-text-align
  "An object's horizontal text alignment when its style has none. Original: oL."
  (fn [object] (get-in object [:data :object-type])))
(defmethod default-text-align :default [_] :left)
(defmethod default-text-align :shape [_] :center)

(defmulti default-vertical-align
  "An object's vertical text alignment when its style has none. Original: pL."
  (fn [object] (get-in object [:data :object-type])))
(defmethod default-vertical-align :default [_] :top)
(defmethod default-vertical-align :shape [_] :center)

(defn alignment-controls
  "Left / center / right text alignment. Original: znh / xnh."
  [ids vk]
  (let [align (selection-value ids vk #(get-in % [:data :style :text-align] (default-text-align %)))
        set-align! (fn [a] (update-objects! ids :undo/set-alignment assoc-in [:data :style :text-align] a))]
    [group
     [button {:icon :text-align-left-20 :tooltip "Align to left" :active? (= align :left) :first? true :data-wc "ctx-bar-align-left"
              :on-click #(set-align! :left)}]
     [button {:icon :text-align-center-20 :tooltip "Center horizontally" :active? (= align :center) :data-wc "ctx-bar-align-center"
              :on-click #(set-align! :center)}]
     [button {:icon :text-align-right-20 :tooltip "Align to right" :active? (= align :right) :last? true :data-wc "ctx-bar-align-right"
              :on-click #(set-align! :right)}]]))

;; ---------------------------------------------------------------------------
;; Per-type contents

(defmulti options*
  "The context bar for a context (an object type, :multi or :locked).
  Original: f7."
  (fn [context _ids _vk] context))

(defmethod options* :default [_ _ _] nil)

(defmulti locked-options
  "Extra controls on a locked object's bar, by type. Original: hdn
  (board.object.views.lock/locked-options)."
  (fn [object-type _ids _vk] object-type))
(defmethod locked-options :default [_ _ _] nil)

(defmethod options* :locked [_ ids vk]
  ;; Original: f7 :locked (with mmh).
  (let [types (set (map #(get-in % [:data :object-type]) (<sub :board.selection.state/selected-objects vk)))
        id (when (= 1 (count ids)) (first ids))]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     [button {:icon :lock-outline-20 :tooltip "Unlock" :active? true :shortcut [c/shift-key "L"]
              :on-click #(flow/dispatch :board.object.state.lock/lock-object-ids vk ids false)}]
     (when (= 1 (count types)) [locked-options (first types) ids vk])
     (when id [comment-buttons id vk])]))

(defmethod options* :multi [_ ids vk]
  [frame {:ids ids :viewport-key vk}
   [filter-selection ids vk]
   [more-buttons ids vk :separator? false]])

(defmethod options* :simple-note [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))]
    [frame {:ids ids :viewport-key vk :aria {:role :toolbar :label :contextbar}}
     [filter-selection ids vk]
     [text-size ids vk {:on-autosize #(update-objects! ids :undo/set-font-size set-autosize-text true)
                        :autosized? (selection-value ids vk #(get-in % [:data :style :autosize-text?] false))}]
     [divider]
     [format-controls ids vk]
     [block-type ids vk]
     (when id [:<> [divider] [link-button id vk] [divider] [mention-button id vk]])
     [wide-divider]
     [color-picker ids vk {:fill-fn swatch-fill
                           :on-change #(flow/dispatch :board.simple-note.state/set-last-color-choice %)}]
     [divider]
     [author-toggle {:show-author? (selection-value ids vk #(get-in % [:data :style :show-author?]))
                     :on-change #(update-objects! ids :undo/toggle-author set-show-author %)}]
     [more-buttons ids vk]]))

(defmethod options* :shape [_ ids vk]
  [frame {:ids ids :viewport-key vk :aria {:role :toolbar :label :contextbar}}
   [filter-selection ids vk]
   [text-button ids vk]
   [wide-divider]
   [:f> change-shape-button ids vk]
   [divider]
   [color-picker ids vk {}]
   [divider]
   [deco-controls ids vk {}]
   [divider]
   [add-icon-button ids :use-icon-deco-key? true :footer [icon-footer ids :hide-placement? true]]
   [divider]
   [rotate-button ids vk]
   [more-buttons ids vk]])

;; An icon object's bar. Original: f7 of :icon (main.js:489708) with DKg (whether the picked icons
;; take a color: they have a filled or outline style; and whether they have several styles).
(defn- icons-styles
  "[color? deco?] for the icons of `objects`: whether any has a glyph (g or o) style, and whether
  any has more than one style. Original: DKg."
  [objects]
  (let [styles (for [o objects
                     :let [versions (<sub :icon.state/icon-versions (icon-name-of o))]
                     :when versions]
                 (set (map #(subs % 0 1) versions)))]
    [(boolean (some #(or (contains? % "g") (contains? % "o")) styles))
     (boolean (some #(> (count %) 1) styles))]))

(defn- icon-deco-controls
  "Multicolor, fill and outline. Original: CKg (BKg, cGg, dGg)."
  [ids vk]
  (let [objects (<sub ::objects ids vk)
        deco-of #(or (get-in % [:data :style :deco]) :multicolor)
        all? (fn [d] (and (seq objects) (every? #(= d (deco-of %)) objects)))
        set-deco! (fn [d] (update-objects! ids :undo/set-deco assoc-in [:data :style :deco] d))]
    [group
     [button {:icon :obj-style-multicolor-20 :tooltip "Multicolor" :active? (all? :multicolor) :first? true
              :on-click #(set-deco! (if (all? :multicolor) nil :multicolor))}]
     [button {:icon :obj-square-fill-20 :tooltip "Fill" :active? (all? :fill) :on-click #(set-deco! :fill)}]
     [button {:icon :obj-style-transparent-20 :tooltip "Outline" :active? (all? :outline) :last? true
              :on-click #(set-deco! :outline)}]]))

(defmethod options* :icon [_ ids vk]
  (let [[color? deco?] (icons-styles (<sub ::objects ids vk))]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     [text-size ids vk {}]
     [wide-divider]
     [add-icon-button ids]
     [divider]
     (when color? [:<> [color-picker ids vk {}] [divider]])
     (when deco? [:<> [icon-deco-controls ids vk] [divider]])
     [rotate-button ids vk]
     [more-buttons ids vk]]))

(def ^:private freehand-kinds
  "The stroke kinds, with their icon's line width. Original: PWg, QWg, jAh."
  [{:tooltip "Thin marker" :style {:deco :outline :type :pen} :width 3}
   {:tooltip "Thick marker" :style {:deco :fill :type :pen} :width 7}
   {:tooltip "Highlighter" :style {:deco :fill :type :marker} :width 12 :faded? true}])

(defn- freehand-kind-controls
  [ids vk]
  (let [current (selection-value ids vk #(select-keys (get-in % [:data :style]) [:deco :type]))]
    (into [group]
          (for [{:keys [tooltip style width faded?] :as k} freehand-kinds
                :let [active? (= style current)]]
            ^{:key tooltip}
            [button {:tooltip tooltip :raw-contents? true :active? active?
                     :first? (= k (first freehand-kinds)) :last? (= k (last freehand-kinds))
                     :on-click #(update-objects! ids :undo/set-deco update-in [:data :style] merge style)}
             [:div {:class "us-7c5ecf85 us-f24a24a4 us-095ad1d2 us-53606eab us-18c54492 us-ff67b874"}
              [:svg {:class (when faded? "us-2b68105a") :height 20 :width 20 :stroke-width width
                     :style {:stroke (if active? "var(--us-fg-on-color-31249f46)" "var(--us-fg-base-elevated-88b39708)")}}
               [:line {:x1 5 :x2 15 :y1 16 :y2 4}]]]]))))

(defmethod options* :freehand [_ ids vk]
  ;; Original: the :freehand context bar (the stroke color, its kind, then B6).
  [frame {:ids ids :viewport-key vk}
   [filter-selection ids vk]
   [color-picker ids vk {}]
   [divider]
   [freehand-kind-controls ids vk]
   [more-buttons ids vk]])

(defmethod options* :code [_ ids vk]
  ;; A code object: its text size, the syntax of its code (cOg), the common buttons.
  ;; Original: NU of :code (the syntax highlighting menu, then the plugin's).
  [frame {:ids ids :viewport-key vk}
   [filter-selection ids vk]
   [text-size ids vk {}]
   [code-language ids vk]
   [divider]
   [line-numbers-button ids vk]
   [more-buttons ids vk]])

(defmethod options* :text [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     [text-size ids vk {}]
     [divider]
     [format-controls ids vk]
     [block-type ids vk]
     (when id [:<> [divider] [link-button id vk] [divider] [mention-button id vk]])
     [divider]
     [alignment-controls ids vk]
     [divider]
     [color-picker ids vk {}]
     [more-buttons ids vk]]))

;; Edit link: a field with the link's address above the bar; Enter saves it,
;; Escape or a click elsewhere closes it. Original: B0g (with zXg).
;; (The Remove link button (nNg, in qNg) is in the editor's link menu, for linked text: editor.link.plugin.insert-link.)
(defn- link-edit*
  [ids vk & [{:keys [tooltip active?] :or {tooltip "Edit link" active? true}}]]
  (r/with-let [open? (r/atom false)
               value (atom "")
               initial (r/atom "")
               focused (atom nil)
               root (atom nil)
               close! (fn [] (reset! open? false))
               listener (fn [^js e]
                          (when (and @open? @root (not (.contains @root (.-target e)))) (close!)))
               _ (js/document.addEventListener "mousedown" listener true)]
    (let [object (first (<sub ::objects ids vk))
          url (get-in object [:data :url])
          below? (< (:y (c/bar-pos)) 125)
          save! (fn []
                  (let [v (str/trim @value)]
                    (when (and (not (str/blank? v)) (not= v url))
                      (update-objects! ids nil (fn [o] (assoc-in o [:data :url] (link/normalize-url v))))
                      ;; The page's title and picture are asked for again, a snapshot taken again.
                      (doseq [id ids]
                        (flow/dispatch :board.link.state/enrich (:file-id vk) id)
                        (flow/dispatch :board.link.state/refresh-snapshot (:file-id vk) id)))
                    (close!)))]
      [:div {:class "us-4bff2973" :ref #(reset! root %)}
       [button {:icon :link-20 :tooltip (when-not @open? tooltip) :active? active? :with-subopts? true
                :on-click (fn [^js e]
                            (.stopPropagation e)
                            (if @open? (close!) (do (reset! value (or url "")) (reset! initial (or url "")) (reset! focused nil) (reset! open? true))))}]
       (when @open?
         [c/popover {:arrow-pos (if below? :top :bottom)
                     :class (str (if below? "us-bc7feefa" "us-edfd5303") " us-63afd5f5 us-63a23450 us-ee7f8558 us-e8150d53")}
          [:div {:class "us-be5e3e02 us-095ad1d2"}
           [:input {:class "us-ce76ce58 us-28dbf9bd us-59fa7508 us-2bec59a7 us-4286499f us-af8a5e27 us-ea8d8d88 us-5fdb58e1 us-0c22c8ff us-75801d75 us-bf33847e us-0874e10e us-3965c3a6"
                    :placeholder "Enter link URL…" :spell-check false :default-value @initial
                    :ref (fn [el] (when (and el (not= el @focused))
                                    (reset! focused el)
                                    (js/setTimeout #(do (.focus el) (.select el)))))
                    :on-change #(reset! value (.. % -target -value))
                    :on-key-down (fn [^js e]
                                   (.stopPropagation e)
                                   (case (.-key e)
                                     "Enter" (do (.preventDefault e) (save!))
                                     "Escape" (close!)
                                     nil))}]
           [:div {:class "us-29a0b051 us-2c0f3c06 us-21b2f230 us-9f326c17 us-089367ae"
                  :on-click (fn [] (reset! value "") (some-> @root (.querySelector "input") (set! -value "")))}
            [icon {:icon :search-clear-20 :color "var(--us-fg-base-elevated-88b39708)"
                   :bg-shapes [:circle {:cx "50%" :cy "50%" :r 9
                                        :style {:fill "var(--us-bg-menu-item-elevated-hover-33b16fac)"}}]}]]]])])
    (finally (js/document.removeEventListener "mousedown" listener true))))

(defn- link-edit [ids vk & [opts]] [:f> link-edit* ids vk opts])

;; A link's bar. Original: f7 :link (main.js:491236-491262).
;; The snapshot button is in this file's :link bar too. Original: f7 :link with q_.
(defn- snapshot-button
  "The picture of the link's page, in a menu of sizes: Thumbnail, the top of the page or all of it,
  as a desktop or as a phone; and Remove snapshot when there is one. Original: TXg with QXg."
  [id vk]
  (r/with-let [open? (r/atom false)]
    (let [object (first (<sub ::objects [id] vk))
          busy? (<sub :board.link.state/busy? id)
          snapshot (get-in object [:data :snapshot])]
      [:div {:class "us-4bff2973"}
       [button {:icon :snapshot-20 :tooltip (when-not @open? "Take snapshot") :with-subopts? true
                :active? (boolean snapshot) :disabled? busy?
                :on-click #(c/toggle-on-click % open?)}]
       [c/menu {:visible? @open?}
        (for [[label icon request] link-state/snapshot-sizes]
          ^{:key label}
          [c/menu-item {:icon icon :title label :selected? (= request (:request snapshot))
                        :on-click (fn [_]
                                    (reset! open? false)
                                    (flow/dispatch :board.link.state/take-snapshot (:file-id vk) id request))}])
        (when snapshot
          [c/menu-item {:icon :snapshot-remove-20 :title "Remove snapshot"
                        :on-click (fn [_]
                                    (reset! open? false)
                                    (flow/dispatch :board.link.state/remove-snapshot (:file-id vk) id))}])]])))

(defmethod options* :link [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     [text-button ids vk]
     [divider]
     [color-picker ids vk {:colors board.simple-note.state/colors
                           :value-fn #(get-in % [:data :style :color] :default)}]
     [wide-divider]
     (when (and id (= :web (get-in (first (<sub ::objects [id] vk)) [:data :link-type]))) [snapshot-button id vk])
     [wide-divider]
     [link-edit ids vk]
     [more-buttons ids vk]]))

;; A card's bar. Original: f7 :task (main.js:498958).
;; The bell, the assignee menu and the tags button (disabled, as in the
;; original for boards without editors).
(def ^:private card-sizes
  [{:size :xs :icon :text-xs-20 :tooltip "Smallest"} {:size :s :icon :text-small-20 :tooltip "Small"}
   {:size :m :icon :text-medium-20 :tooltip "Medium"} {:size :l0 :icon :text-large-20 :tooltip "Large"}])

(defn- card-size-controls [ids vk]
  (let [current (selection-value ids vk #(get-in % [:data :size] :m))]
    (into [group]
          (for [{:keys [size icon tooltip]} card-sizes]
            ^{:key size}
            [button {:icon icon :tooltip tooltip :active? (= size current)
                     :first? (= size :xs) :last? (= size :l0)
                     :on-click #(flow/dispatch :board.text.state/set-text-size ids size)}]))))

(defn- tags-button
  "Adds tags to the cards' tasks: with a server a field opens to name one (the
  first tag makes the page's Tags field appear); without, the button is
  disabled as in the original. Original: YBh."
  [task-ids]
  (r/with-let [open? (r/atom false)]
    (if-not (api/server-mode?)
      [:div {:class "us-4bff2973"}
       [button {:icon :tag-20 :with-subopts? true :disabled? true :force-tooltip? true
                :tooltip "Unable to edit tags in tasks without editor access"}]]
      [:div {:class "us-4bff2973"}
       [button {:icon :tag-20 :with-subopts? true :tooltip (when-not @open? "Add tags")
                :on-click #(swap! open? not)}]
       (when @open?
         [c/popover {:arrow-pos :bottom :class "us-edfd5303 us-63afd5f5 us-e8150d53"}
          [:input {:placeholder "Add tag…" :auto-focus true :data-wc "card-tag-input"
                   :style {:padding "6px 8px" :width 180 :background "transparent" :color "inherit" :border 0 :outline 0}
                   :on-key-down (fn [^js e]
                                  (.stopPropagation e)
                                  (case (.-key e)
                                    "Enter" (let [v (.. e -target -value)]
                                              (doseq [t task-ids] (flow/dispatch :board.plan.task.state/add-tag t v))
                                              (reset! open? false))
                                    "Escape" (reset! open? false)
                                    nil))}]])])))

(defmethod options* :task [_ ids vk]
  [frame {:ids ids :viewport-key vk}
   [filter-selection ids vk]
   (when (= 1 (count ids))
     [:<>
      [button {:icon :expand-20 :tooltip "Expand card" :shortcut [c/mod-key "Enter"]
               :on-click #(some->> (selection-value ids vk (fn [o] (get-in o [:data :task-ref :item-id])))
                                   (flow/dispatch :board.plan.task.state/open-page))}]
      [wide-divider]])
   ;; A card in a stack has the stack's size.
   (when-not (some #(= :stack (get-in % [:data :group-type])) (<sub ::objects ids vk))
     [:<> [card-size-controls ids vk] [divider]])
   [color-picker ids vk {:colors board.simple-note.state/colors}]
   [wide-divider]
   (let [user-id (<sub :account.state.user/user-id)
         task-ids (keep #(get-in % [:data :task-ref :item-id]) (<sub ::objects ids vk))
         following? (every? #(contains? (set (get-in % [:data :task-ref :followers])) user-id) (<sub ::objects ids vk))]
     [button {:icon :bell-20 :active? following?
              :tooltip (if following? "Stop receiving notifications for comments" "Receive notifications for comments")
              :on-click #(doseq [t task-ids] (flow/dispatch :board.plan.task.state/set-following t user-id (not following?)))}])
   [wide-divider]
   (let [task-ids (keep #(get-in % [:data :task-ref :item-id]) (<sub ::objects ids vk))
         assigned (distinct (keep #(get-in % [:data :task-ref :assigned-to]) (<sub ::objects ids vk)))]
     [assignee/assignee-button {:board-id (:file-id vk) :assigned assigned
                                :on-assign (fn [user-id] (doseq [t task-ids] (flow/dispatch :board.plan.task.state/assign t user-id)))}])
   [wide-divider]
   [tags-button (keep #(get-in % [:data :task-ref :item-id]) (<sub ::objects ids vk))]
   [wide-divider]
   [duplicate-button vk]
   [wide-divider]
   [overflow-menu vk]])

;; A note's bar: expand it (one selected), its size (none in a stack: a stack
;; sets it), its color, whether the user follows it and who it is assigned to.
;; Original: f7 :note (main.js:495429).
(defmethod options* :note [_ ids vk]
  (let [notes (<sub ::objects ids vk)
        user-id (<sub :account.state.user/user-id)
        board-id (:file-id vk)
        following? (every? #(contains? (set (get-in % [:data :follower-ids])) user-id) notes)
        assigned? (every? #(some? (get-in % [:data :assignee-id])) notes)]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     (when (= 1 (count ids))
       [:<>
        [button {:icon :expand-20 :tooltip "Expand card" :shortcut [c/mod-key "Enter"]
                 :on-click #(flow/dispatch :board.plan.note.state/open-note-modal vk (first ids))}]
        [wide-divider]])
     (when-not (some #(get-in % [:data :parent-object-id]) notes)
       [:<> [card-size-controls ids vk] [divider]])
     [color-picker ids vk {:colors board.simple-note.state/colors
                           :value-fn #(get-in % [:data :style :color] :blue)
                           :on-change #(flow/dispatch :board.plan.note.state/set-last-color-choice %)}]
     [wide-divider]
     [button {:icon :bell-20 :active? following?
              :tooltip (if following? "Stop receiving notifications for comments" "Receive notifications for comments")
              :on-click #(doseq [id ids]
                           (flow/dispatch :board.plan.note.state/set-following board-id id user-id (not following?)))}]
     [wide-divider]
     [:div {:class "us-4bff2973"}
      [group [button {:icon :avatar-outline-20 :with-subopts? true :active? assigned?
                      :tooltip (if assigned? "Unassign" "Assign to me")
                      :on-click #(doseq [id ids] (flow/dispatch :board.plan.note.state/assign board-id id (when-not assigned? user-id)))}]]]
     [more-buttons ids vk]]))

;; ---------------------------------------------------------------------------
;; Sequence diagrams. Original: f7 :sequence-diagram (XCh with hEh, and xEh and
;; DEh for a selected participant and event).

(def ^:private part-colors
  [[:dark-purple "Purple"] [:blue "Blue"] [:green "Green"] [:orange "Orange"] [:red "Red"] [:whimsy-blue "Light blue"]
   [:light-gray "Gray"]])

(defn- part-color-button
  "A button opening the colors a participant or event can have. Original:
  mEh (a participant's color picker)."
  [id sub]
  (r/with-let [open? (r/atom false)]
    [:div {:class "us-4bff2973" :style {:position "relative"}}
     [button {:icon :obj-style-multicolor-20 :tooltip (when-not @open? (if (= :participant (:sub-object-type sub)) "Participant color" "Event color"))
              :on-click #(c/toggle-on-click % open?)}]
     [c/menu {:visible? @open?}
      (for [[color title] part-colors]
        ^{:key color}
        [c/menu-item {:title title :on-click (fn []
                                               (reset! open? false)
                                               (flow/dispatch :board.sequence-diagram.compound.state/set-part-color id sub color))}])]]))

(defn- participant-type-glyph
  "The icon of participant type `type`: its icon, or a box for a plain
  participant. Original: nEh."
  [type size]
  (if-let [icon-name (diagram/type-icons type)]
    [icon-views/glyph {:icon-name icon-name :size size}]
    [:svg {:width size :height size :viewBox "0 0 16 16" :fill "none" :xmlns "http://www.w3.org/2000/svg"}
     [:rect {:x 2 :y 3 :width 12 :height 10 :rx 2 :stroke "currentColor" :stroke-width 1.5 :fill "none"}]]))

(defn- participant-type-button
  "A button opening the types a participant has, showing its own. Original:
  vEh with sEh, which sets it with M6e."
  [id sub object]
  (r/with-let [open? (r/atom false)]
    (let [current (diagram/participant-type object (:identifier sub))]
      [:div {:class "us-4bff2973" :style {:position "relative"}}
       [button {:tooltip (when-not @open? "Participant type") :on-click #(c/toggle-on-click % open?)
                :raw-contents? true :width 40 :active? @open?}
        [:span {:style {:display :flex :align-items :center :justify-content :center :width 40 :height 28}}
         [participant-type-glyph current 16]]]
       [c/menu {:visible? @open?}
        [:div {:style {:display :flex :flex-wrap :wrap :width 128}}
         (for [type diagram/participant-types]
           ^{:key type}
           [common.tooltip/tooltip {:tooltip (diagram/type-labels type) :alignment :top :distance 10}
            [c/grid-item {:selected? (= type current) :size 32
                          :on-click (fn []
                                      (reset! open? false)
                                      (flow/dispatch :board.sequence-diagram.compound.state/set-participant-type
                                                     id (:identifier sub) type))
                          :style {:color (if (= type current) "var(--us-fg-on-color-31249f46)" "var(--us-fg-base-elevated-88b39708)")}}
             [participant-type-glyph type 16]]])]]])))

(defn- edit-part-button [id vk]
  [button {:icon :text-24 :tooltip "Edit text" :shortcut ["Enter"]
           :on-click #(flow/dispatch :board.sequence-diagram.compound.state/edit-selected vk id)}])

(defn- comment-part-button
  "Add comment on the part, or View comment once it has one. Original: iEh."
  [id sub vk]
  (let [commented? (<sub :board.sequence-diagram.compound.comment.state/sub-object-comment? (:file-id vk) id (:identifier sub))]
    [button {:icon :comment-outline-20 :aria-label :comment :tooltip (if commented? "View comment" "Add comment")
             :active? commented?
             :on-click #(flow/dispatch :board.sequence-diagram.compound.comment.state/comment-part vk id (:identifier sub))}]))

(defn- delete-part-button [id sub]
  [button {:icon :delete-outline-20 :tooltip "Delete" :shortcut ["Delete"]
           :on-click #(flow/dispatch :board.sequence-diagram.compound.state/delete-part id sub)}])

(defmethod options* :sequence-diagram [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))
        sub (when id (<sub :board.compound.selection/selected-sub-object id))]
    (case (:sub-object-type sub)
      :participant
      [frame {:ids ids :viewport-key vk}
       [edit-part-button id vk]
       [wide-divider]
       [part-color-button id sub]
       [wide-divider]
       [participant-type-button id sub (first (<sub ::objects ids vk))]
       [wide-divider]
       [group
        [button {:icon :arrow-left-16 :tooltip "Add participant left" :shortcut [c/alt-key "←"] :in-group? true :first? true
                 :on-click #(flow/dispatch :board.sequence-diagram.compound.state/add-participant-beside vk id (:identifier sub) :left)}]
        [button {:icon :arrow-right-16 :tooltip "Add participant right" :shortcut [c/alt-key "→"] :in-group? true :last? true
                 :on-click #(flow/dispatch :board.sequence-diagram.compound.state/add-participant-beside vk id (:identifier sub) :right)}]]
       [wide-divider]
       [comment-part-button id sub vk]
       [delete-part-button id sub]]

      :event
      [frame {:ids ids :viewport-key vk}
       [edit-part-button id vk]
       [wide-divider]
       [part-color-button id sub]
       [wide-divider]
       [button {:icon :obj-style-transparent-dashed-20 :tooltip "Toggle dashed line" :shortcut ["-"]
                :active? (= :dashes (get-in (diagram/event (first (<sub ::objects ids vk)) (:identifier sub)) [:style :deco]))
                :on-click #(flow/dispatch :board.sequence-diagram.compound.state/toggle-dashed id (:identifier sub))}]
       [button {:icon :flip-horizontal-20 :tooltip "Flip endpoints" :shortcut ["F"]
                :on-click #(flow/dispatch :board.sequence-diagram.compound.state/flip-event id (:identifier sub))}]
       [wide-divider]
       [comment-part-button id sub vk]
       [delete-part-button id sub]]

      ;; The diagram: split back into actors and connectors.
      [frame {:ids ids :viewport-key vk}
       [filter-selection ids vk]
       [button {:icon :obj-ungroup-20 :tooltip "Split"
                :on-click #(flow/dispatch :board.sequence-diagram.compound.combine/split-selected vk)}]
       [more-buttons ids vk]])))

;; Sorts the cards of the stack. Original: umh.
(def ^:private sort-choices
  [[:newest "Newest"] [:oldest "Oldest"] [:latest-comment "Latest comment"] [:most-comments "Most comments"]
   [:most-votes "Most votes"]])

(defn- sort-button [ids vk]
  (r/with-let [open? (r/atom false)]
    [:div {:class "us-4bff2973" :style {:position "relative"}}
     [button {:icon :sort-descending-20 :tooltip (when-not @open? "Sort by") :on-click #(c/toggle-on-click % open?)}]
     [c/menu {:visible? @open?}
      (for [[k title] sort-choices]
        ^{:key k}
        [c/menu-item {:title title :on-click (fn []
                                              (reset! open? false)
                                              (doseq [id ids] (flow/dispatch :board.plan.stack.state/sort-cards vk id k)))}])]]))

;; A stack's bar. Original: f7 :stack. The default card color is the stack's own
;; color ([:data :style :color], read by Iyf when a card is added); the
;; button that shows the cards in the sidebar is for one stack (wmh).
(defmethod options* :stack [_ ids vk]
  [frame {:ids ids :viewport-key vk}
   [filter-selection ids vk]
   [text-button ids vk]
   [wide-divider]
   [text-size ids vk {}]
   [divider]
   [color-picker ids vk {:colors (remove #{:white} board.simple-note.state/colors)
                         :tooltip "Default card color"
                         :value-fn #(get-in % [:data :style :color] :blue)}]
   [divider]
   [sort-button ids vk]
   [wide-divider]
   (when (= 1 (count ids))
     (let [open? (= (first ids) (:stack-id (<sub :board.plan.stack.panel-state/panel)))]
       [button {:icon :stack-sidebar-20 :tooltip (if open? "Hide sidebar" "Show cards in sidebar") :active? open?
                :on-click #(flow/dispatch :board.plan.stack.panel-state/toggle-panel (first ids))}]))
   [more-buttons ids vk]])

(defmethod options* :connector [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     [text-button ids vk]
     [divider]
     [color-picker ids vk {}]
     [divider]
     [connector-stroke-controls ids vk]
     [divider]
     [:f> endpoint-control ids vk false]
     [swap-endpoints-button ids]
     [:f> endpoint-control ids vk true]
     [divider]
     [elbow-button ids vk]
     (if id
       [:<>
        [wide-divider]
        [add-like-this-button id]
        [comment-buttons id vk]
        [wide-divider]
        [overflow-menu vk]]
       [more-buttons ids vk])]))

;; Original: sch with rch and qch.
(defn- frame-type-controls
  "A device frame's status bar, keyboard and orientation buttons (those of
  the frame type, when all the frames are of one), the buttons of one key
  grouped, a divider between the groups."
  [ids vk]
  (let [objects (<sub ::objects ids vk)
        types (set (map frame-model/frame-type objects))
        items (when (= 1 (count types)) (frame-model/frame-controls (first types)))
        landscape? (and (seq objects) (every? frame-model/landscape? objects))
        control (fn [item pos]
                  (let [disabled? (boolean (and (:portrait-only? item) landscape?))
                        active? (and (not disabled?)
                                     (apply = (:value item) (map #(frame-model/control-value % item) objects)))
                        grouped? (some? pos)]
                    [button (cond-> {:icon (:icon item) :tooltip (:tooltip item) :active? active? :disabled? disabled?
                                     :in-group? grouped?
                                     :first? (and grouped? (zero? (first pos)))
                                     :last? (and grouped? (= (first pos) (dec (second pos))))
                                     :on-click (fn []
                                                 (doseq [id ids]
                                                   (flow/dispatch :board.object.state.upd/update-object-attrs id
                                                                  [:data (:key item)] (when-not active? (:value item))))
                                                 (when (:reset-size? item) (flow/dispatch :board.frame.state/reset-size ids))
                                                 (flow/dispatch ::undo/reg-checkpoint))}
                              (:icon-style item) (assoc :icon-style (:icon-style item)))]))]
    (when (seq items)
      (conj
       (into [:<>]
            (map-indexed (fn [i g]
                           ^{:key i}
                           [:<>
                            (when (pos? i) [divider])
                            (if (= 1 (count g))
                              [control (first g) nil]
                              (into [group] (map-indexed (fn [j item] ^{:key j} [control item [j (count g)]])) g))]))
            (partition-by :key items))
       [divider]))))

(defmethod options* :frame [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     (when id [:<> [rename-button id vk] [wide-divider]])
     [frame-type-controls ids vk]
     [color-picker ids vk {}]
     [divider]
     [frame-deco-controls ids vk]
     [divider]
     [clip-button ids vk]
     [more-buttons ids vk]]))

(defn- enter-group-button
  "Original: lAh."
  [vk id]
  [button {:on-click (fn []
                       (flow/dispatch :board.selection.state/unselect-objects vk)
                       (flow/dispatch :board.group.object.state/set-active-group-id vk id))
           :tooltip "Enter Group" :shortcut ["Enter" :or "Double-click"] :icon :enter-20}])

(defn- ungroup-button
  "Original: mAh."
  [vk ids]
  [button {:on-click #(flow/dispatch :board.group.state.upd/ungroup-groups vk ids)
           :tooltip "Ungroup" :shortcut [c/mod-key c/shift-key "G"] :icon :obj-ungroup-20}])

(defn- attachment-kind
  "The kind (:image, :video, a file's) all of `objects` are, else nil. Original: vk over wF."
  [objects]
  (single-value (map #(attachment-model/kind (attachment-model/attachment %)) objects)))

(defn- download-button
  "Saves the file. Original: SNg."
  [object]
  [button {:icon :download-20 :tooltip "Download file" :disabled? (not (attachment-model/completed? object))
           :on-click #(attachment-upload/download! (attachment-model/attachment object))}])

(defn- replace-button
  "Picks another file for the attachment to hold. Original: fnh (uRg)."
  [object vk]
  [button {:icon :image-replace-20 :disabled? (not (attachment-model/completed? object))
           :tooltip (case (attachment-model/kind (attachment-model/attachment object))
                      :image "Replace image"
                      :video "Replace video"
                      "Replace file")
           :on-click #(attachment-state/open-file-input! vk :file (:item-id object))}])

(defn- frame-button
  "A white border around a picture. Original: Omh."
  [ids vk]
  (let [framed? (selection-value ids vk attachment-model/framed?)]
    [button {:icon :frame-20 :tooltip "Frame" :active? framed?
             :on-click (fn []
                         (doseq [id ids] (flow/dispatch :board.image.state/toggle-frame id (not framed?)))
                         (flow/dispatch ::undo/reg-checkpoint :operation :undo/toggle-frame))}]))

(defn- scale-button
  "Back to the picture's own size. Original: Rmh."
  [ids vk]
  [button {:icon :scale-100-20 :tooltip "Scale to 100%" :disabled? (true? (selection-value ids vk attachment-model/at-100?))
           :on-click (fn []
                       (doseq [id ids] (flow/dispatch :board.image.state/reset-scale id))
                       (flow/dispatch ::undo/reg-checkpoint :operation :undo/reset-scale))}])

(defn- crop-button
  "Original: Vmh."
  [object vk]
  (when (crop-state/croppable? object)
    [button {:icon :crop-constrained-20 :tooltip "Crop image" :aria-label "Crop image" :data-wc "crop-button"
             :on-click #(flow/dispatch :board.image.crop.state/start-crop vk (:item-id object))}]))

(defn- flip-button
  "Original: Xmh."
  [ids]
  [button {:icon :flip-horizontal-20 :tooltip "Flip horizontal"
           :on-click #(update-objects! ids :undo/flip attachment-model/flipped)}])

(defn- file-rename-button
  "Edits the name a file card shows. Original: knh."
  [id vk]
  (let [editing? (<sub :board.input.state/is-input-object-id? id vk)]
    [button {:icon :rename-20 :active? editing? :tooltip (if editing? "Finish renaming" "Rename")
             :shortcut (if editing? ["Esc"] ["Enter"])
             :on-click (fn []
                         (if editing?
                           (flow/dispatch :board.input.state/unset-input-object-id)
                           (do (flow/dispatch :board.viewport.main.state/scroll-object-into-view (first (<sub ::objects [id] vk)) :text-rect? true)
                               (flow/dispatch :board.input.state/set-input-object-id id vk :force? true :autoselect :all))))}]))

(defn- preview-button
  "Opens a PDF in the viewer. Original: hnh."
  [object]
  (when (attachment-model/pdf? object)
    [:<> [button {:icon :expand-20 :tooltip "Preview" :disabled? (not (attachment-model/completed? object))
                  :on-click #(flow/dispatch :app.root.state/push-modal :common.attachment.views.pdf/pdf-viewer-modal
                                            {:attachment (attachment-model/attachment object)})}]
     [wide-divider]]))

;; An attachment's bar depends on what the selected ones are. Original: f7 of :object
;; (inh for pictures, jnh for videos, mnh for any other file; main.js:495771).
(defmethod options* :attachment [_ ids vk]
  (let [objects (<sub ::objects ids vk)
        id (when (= 1 (count ids)) (first ids))
        object (when id (first objects))
        kind (attachment-kind objects)]
    [frame {:ids ids :viewport-key vk}
     (case kind
       :image [:<>
               [filter-selection ids vk]
               (when object [:<> [download-button object] [wide-divider]])
               [text-button ids vk]
               [wide-divider]
               [frame-button ids vk]
               [divider]
               [scale-button ids vk]
               (when object
                 [:<> [divider] [crop-button object vk] [divider] [rotate-button ids vk]
                  [divider] [flip-button ids] [divider] [replace-button object vk]])
               [more-buttons ids vk]]
       :video [:<>
               (when object [:<> [download-button object] [wide-divider]])
               [text-button ids vk]
               [wide-divider]
               [frame-button ids vk]
               [divider]
               [scale-button ids vk]
               (when object [:<> [divider] [replace-button object vk]])
               [more-buttons ids vk]]
       [:<>
        [filter-selection ids vk]
        (when object
          [:<> [preview-button object] [download-button object] [divider] [file-rename-button id vk]
           [divider] [replace-button object vk] [wide-divider]])
        (when object [:<> [access/link-access-button object] [divider]])
        [more-buttons ids vk :separator? false]])]))

(defmethod options* :group [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     (when id [:<> [enter-group-button vk id] [divider]])
     [ungroup-button vk ids]
     [more-buttons ids vk]]))

(defn- collapse-button
  "Collapses the selected nodes, or expands them. Original: J0g."
  [vk objects]
  (let [collapsed? (<sub :board.mindmap.state/every-selected-collapsed? vk)
        deg (case (mindmap-style (first objects) :side) :bottom 90 :left 180 :top 270 0)]
    [button {:tooltip "Collapse" :shortcut [c/mod-key "/"] :icon :obj-mind-map-connector-collapse-20
             :icon-style {:transform (str "rotate(" deg "deg)")} :active? collapsed?
             :on-click #(board.mindmap.state/toggle-collapse-selected! vk)}]))

(defmethod options* :mindmap [_ ids vk]
  (let [id (when (= 1 (count ids)) (first ids))
        objects (<sub ::objects ids vk)
        roots? (some #(get-in % [:data :is-root?]) objects)
        ;; Original: branch-ids (f0g).
        branch-ids (seq (map :item-id (remove #(get-in % [:data :is-root?]) objects)))
        with-children (<sub :board.mindmap.state.contextbar/with-children ids)]
    [frame {:ids ids :viewport-key vk}
     [filter-selection ids vk]
     [format-controls ids vk]
     (when id [:<> [block-type ids vk] [divider] [link-button id vk] [divider] [mention-button id vk]])
     [wide-divider]
     (when roots? [:<> [mindmap-layout-controls ids vk] [divider] [mindmap-lines-controls ids vk] [divider]])
     (when branch-ids [:<> [mindmap-branch-controls branch-ids vk] [divider]
                       [color-picker branch-ids vk {:value-fn #(mindmap-style % :color)}] [divider]])
     ;; Original: V0g. The node's text is the default search, but not the
     ;; "Mind map" a new node starts with.
     [add-icon-button ids :use-icon-deco-key? true
      :default-search (<sub :board.mindmap.state.contextbar/default-icon-search-text (first ids))
      :footer [icon-footer ids :hide-placement? true]]
     ;; Only nodes with children collapse.
     (when (seq with-children) [:<> [divider] [collapse-button vk (<sub ::objects with-children vk)]])
     (when id [:<> [wide-divider] [generate-ideas-button id vk]])
     [more-buttons ids vk]]))

;; ---------------------------------------------------------------------------
;; The bar while editing text

(defn- finish-editing-button
  "Original: Enh."
  []
  [button {:on-click (fn []
                       (flow/dispatch :board.contextbar.state/set-force-suboptions? false)
                       (flow/dispatch :board.input.state/unset-input-object-id))
           :tooltip (if (<sub :board.input.state/input-active?) "Finish editing" "Back")
           :shortcut ["Esc"]
           :icon :chevron-left-20}])

(defn- vertical-alignment-controls
  "Top / middle / bottom text alignment. Original: Dnh."
  [ids vk]
  (let [align (selection-value ids vk #(get-in % [:data :style :vertical-align] (default-vertical-align %)))
        set-align! (fn [a] (update-objects! ids :undo/set-alignment assoc-in [:data :style :vertical-align] a))]
    [group
     [button {:icon :text-align-top-20 :tooltip "Align to top" :active? (= align :top) :in-group? true :first? true
              :on-click #(set-align! :top)}]
     [button {:icon :text-align-middle-20 :tooltip "Center vertically" :active? (= align :center) :in-group? true
              :on-click #(set-align! :center)}]
     [button {:icon :text-align-bottom-20 :tooltip "Align to bottom" :active? (= align :bottom) :in-group? true
              :last? true :on-click #(set-align! :bottom)}]]))

(defn flat-format-controls
  "Bold, italic, strikethrough, code and highlight side by side, for the
  components whose text takes no links. Original: xKg's flat form."
  [ids vk]
  (let [objects (<sub ::objects ids vk)
        marks [[:b :text-bold-20 "Bold" [c/mod-key "B"]] [:i :text-italic-20 "Italic" [c/mod-key "I"]]
               [:s :text-strikethrough-20 "Strikethrough" [c/mod-key c/shift-key "X"]]
               [:code :text-code-inline-20 "Code" [c/mod-key c/shift-key "K"]]
               [:highlight :text-highlight-20 "Highlight" [c/mod-key c/shift-key "H"]]]]
    [:div {:class "us-4bff2973"}
     (into [group]
           (map-indexed (fn [i [mark icon tooltip shortcut]]
                          (let [active? (mark-active? objects ids vk mark)]
                            ^{:key mark}
                            [button {:icon icon :tooltip tooltip :shortcut shortcut :active? active?
                                     :first? (zero? i) :last? (= i (dec (count marks)))
                                     :on-click #(toggle-mark! ids vk mark active?)}])))
           marks)]))

(defmulti text-extras
  "What an object adds at the end of its editing bar (a tab's icon and state).
  Original: kdn."
  (fn [object _ids _vk] (get-in object [:data :object-type])))
(defmethod text-extras :default [_ _ _] nil)

(defmulti text-features
  "What the text editor of an object supports, which decides the editing
  bar's controls. Original: the N5 editor feature checks (eEm text size,
  qEm alignment, SJg block types, wEm text color, kEm vertical alignment)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod text-features :default [_] #{:text-size :block-types :align})
(defmethod text-features :shape [_] #{:text-size :block-types :align :vertical-align})
(defmethod text-features :connector [_] #{:text-size :block-types :text-color :label-background})
;; A picture's caption has no alignment: it is centered.
(defmethod text-features :attachment [_] #{:text-size :block-types})

(defn- label-background-controls
  "No background / White background for connector labels, unless every
  connector is a thick one. Original: kdn (:connector) with goh, eoh, foh."
  [ids vk]
  (let [objects (<sub ::objects ids vk)]
    (when-not (every? connector-model/fill? objects)
      (let [bgs (set (map #(get-in % [:data :style :bg-deco]) objects))
            set-bg! (fn [value]
                      (doseq [id ids]
                        (flow/dispatch :board.object.state.upd/update-object-attrs id [:data :style :bg-deco] value))
                      (flow/dispatch ::undo/reg-checkpoint))]
        [:<>
         [divider]
         [group
          [button {:icon :obj-fill-transparent-20 :tooltip "No background" :active? (= bgs #{nil}) :in-group? true
                   :first? true :on-click #(set-bg! nil)}]
          [button {:icon :obj-square-fill-20 :tooltip "White background" :active? (= bgs #{:white}) :in-group? true
                   :last? true :on-click #(set-bg! :white)}]]]))))

(defmethod options* :subopt-text [_ ids vk]
  ;; Original: f7 :subopt-text.
  (let [id (when (= 1 (count ids)) (first ids))
        features (reduce set/intersection (map text-features (<sub ::objects ids vk)))]
    [frame {:ids ids :viewport-key vk}
     [finish-editing-button]
     (when (:text-size features) [:<> [divider] [text-size ids vk {}]])
     [divider]
     (if (:flat-format features) [flat-format-controls ids vk] [format-controls ids vk])
     (when (:block-types features) [block-type ids vk])
     (when (and id (or (:block-types features) (:link-mention features)))
       [:<> [divider] [link-button id vk] [divider] [mention-button id vk]])
     (when (:align features) [:<> [divider] [alignment-controls ids vk]])
     (when (:text-color features) [:<> [divider] [color-picker ids vk {:text-color? true}]])
     (when (:vertical-align features) [:<> [divider] [vertical-alignment-controls ids vk]])
     (when (:label-background features) [label-background-controls ids vk])
     (when id (text-extras (first (<sub ::objects ids vk)) ids vk))]))
