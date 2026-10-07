(ns folder.views.content
  "A folder page: the create buttons, then the folder's items as a grid of
  cards, with the action bar in the corner. Original: folder.views.content
  (JPi/IPi, main.js:365440-365505; Eqi, Fqi, Gqi at 505366-508370)."
  (:require [app.pane.views :as pane-views]
            [board.actionbar.views :as actionbar]
            [folder.multiselect.state :as multiselect]
            [folder.multiselect.views :as multiselect-views]
            [folder.views.grid :as grid]
            [folder.state]
            [folder.views.titlebar]
            [items.dnd.navitem.state]
            [items.explorer.create.views :as create]
            [items.explorer.state :as explorer]
            [items.state :as items]
            [items.state.access]
            [local.portability :as portability]
            [page.import-markdown :as import-markdown]
            [items.trash.views]
            [items.views.content :as content]
            [multipage.views]
            [navbar.views.items :as nav-items]
            [reagent.core :as r]
            [red.content-size]
            [red.keyboard.views :as kb]
            [red.platform :as platform]
            [red.react :as react]
            [theme.editor.state]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private drop-zone-class (str (gensym "drop-zone")))

(defn- drop-zone
  "Accepts files dropped from the desktop. Original: Eqi."
  [{:keys [item data-wc]} & children]
  ;; Dropping desktop files (Aid, ppi) imports our `.boards` files into the folder (local.portability),
  ;; and markdown files as docs (page.import-markdown); the original's .whi importer (rwc) is the hosted app's.
  (r/with-let [over? (r/atom false)]
    (let [files (fn [^js e] (filter #(or (portability/importable-file? %) (import-markdown/markdown-file? %))
                                    (array-seq (.. e -dataTransfer -files))))
          progress (<sub ::import-markdown/progress (:item-id item))
          has-files? (fn [^js e] (some #(= "Files" %) (array-seq (.. e -dataTransfer -types))))
          can? (<sub :items.state.access/can-write-content? (:item-id item))]
      [:div {:class (cx drop-zone-class (css :position :relative) "us-4f9e728c us-4275dd15")
             :data-wc data-wc
             :style (when @over? {:outline "2px dashed currentColor" :outline-offset "-4px"})
             :on-drag-over (fn [^js e] (when (and can? (has-files? e)) (.preventDefault e) (reset! over? true)))
             :on-drag-leave (fn [_] (reset! over? false))
             :on-drop (fn [^js e]
                        (reset! over? false)
                        (when (and can? (seq (files e)))
                          (.preventDefault e)
                          (let [fs (files e)]
                            (when-let [boards (seq (filter portability/importable-file? fs))]
                              (portability/import-files! boards (:item-id item)))
                            (import-markdown/import-files! fs (:item-id item)))))}
       (into [:<>] children)
       ;; Original: qpi, the import's progress over the folder.
       (when-let [{:keys [total left]} progress]
         [:div {:data-wc "markdown-import-progress" :role :progressbar
                :aria-valuenow (- total left) :aria-valuemax total
                :style {:position :absolute :top 0 :left 0 :right 0 :height "3px" :z-index 10
                        :background "rgba(124,92,255,.15)"}}
          [:div {:style {:height "100%" :background "oklch(58% .230702 301)"
                         :width (str (* 100 (/ (- total left) (max total 1))) "%")}}]])])))

(defonce ^:private pending-dispatch (atom nil))

(defn- debounced-dispatch
  "Dispatches `event` once no other call came within `ms`. Original: Sr."
  [ms event]
  (some-> @pending-dispatch js/clearTimeout)
  (reset! pending-dispatch (js/setTimeout #(do (reset! pending-dispatch nil) (flow/dispatch event)) ms)))

(defn- scroll-container
  "Renders more items as the end comes near. Original: Fqi."
  [{:keys [class style on-scroll]} & children]
  (r/with-let [_ (flow/dispatch-sync ::explorer/reset-rendered-items)]
    [:div {:class class
           :style style
           :on-scroll (fn [^js e]
                        (let [el (.-target e)
                              height (.-height (.getBoundingClientRect el))
                              left (/ (- (.-scrollHeight el) (+ (.-scrollTop el) height)) height)]
                          ;; As in the original, fewer items are rendered only when
                          ;; the scroll height drops below 0.3px, which never happens.
                          (cond (< left 0.5) (debounced-dispatch 50 ::explorer/increase-rendered-items)
                                (< (.-scrollHeight el) 0.3) (debounced-dispatch 50 ::explorer/decrease-rendered-items)))
                        (when on-scroll (on-scroll e)))}
     (into [:<>] children)]))

(defn- drop-highlight
  "The box around the whole folder page while items are dragged over it.
  Original: Spi."
  [item-id]
  (when-not (<sub :items.dnd.navitem.state/dragged-item-id? item-id)
    [:div {:class (cx (css :position :absolute :top 0 :left 0 :width "100%" :bottom 0 :z-index 1 :border-radius "2px"
                           :pointer-events :none)
                      (css :border-color (v :fg-accent-blue) :border-width "2px" :border-style :solid))}]))

(defn- dnd-container*
  [{:keys [item]} children]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))]
    (into [nav-items/dnd-item {:item item :draggable? false :class (css :padding 0 :height "100%")
                               :could-accept-drop? (<sub :items.state.access/can-write-content? (:item-id item))
                               :context (str "items.explorer.views/explorer-" pane-id)
                               :indicator drop-highlight
                               ;; Dropping on the page moves the items into the folder (Xek).
                               :on-drop (fn [state] (flow/dispatch :items.dnd.navitem.state/on-folder-drop item state))}]
          children)))

(defn- dnd-container
  "Original: Gqi (around CCe, the explorer's drop target)."
  [props & children]
  [:f> dnd-container* props children])

(defn- shortcuts
  "Select all, clear the selection, delete it. Original: hpi."
  [item-id]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))]
    [kb/bindings {"defmod-a" #(do (flow/dispatch ::multiselect/select-all item-id pane-id) true)
                  "esc" #(when @(flow/subscribe ::multiselect/multiselect? pane-id)
                           (flow/dispatch ::multiselect/clear-selection pane-id)
                           true)
                  "backspace" #(when @(flow/subscribe ::multiselect/can-delete? pane-id)
                                 (flow/dispatch ::multiselect/delete-selected-items item-id pane-id)
                                 true)
                  "delete" #(when @(flow/subscribe ::multiselect/can-delete? pane-id)
                              (flow/dispatch ::multiselect/delete-selected-items item-id pane-id)
                              true)}]))

(defn- library-bar
  "The template library folder's bar: New template and New color theme. (The
  original's third button, Browse Boards templates, opens the hosted gallery.)
  Original: Ooi with Koi and Loi."
  [item]
  (let [button (fn [title wc event]
                 [:button {:type :button :data-wc wc :on-click #(flow/dispatch event (:item-id item))
                           :style {:padding "8px 14px" :border-radius "6px" :cursor :pointer :font "inherit" :font-weight 500
                                   :border "1px solid var(--us-border-base-1a2a8605)"
                                   :background "var(--us-bg-base-4315fdef)" :color "var(--us-fg-base-3a2db074)"}}
                  title])]
    [:div {:data-wc "library-bar" :style {:display :flex :gap "8px" :padding "16px 24px 0"}}
     (when (<sub :items.state.access/can-write-content? (:item-id item))
       [:<>
        [button "New template" "library-new-template" :theme.editor.state/new-template]
        [button "New color theme" "library-new-theme" :theme.editor.state/new-color-theme]])]))

(defn- mobile-notice
  "Says what phones can do. Original: the notice of api shown on mobile."
  []
  [:div {:data-wc "mobile-notice"
         :style {:margin "16px 24px 0" :padding "12px 16px" :border-radius "6px" :font-size "14px"
                 :background "var(--us-bg-subtle-2de10dc3)" :color "var(--us-fg-base-3a2db074)"}}
   "Boards offers a limited view/comment-only functionality on mobile. "
   "Full editing experience is available in desktop browsers."])

(defn- notices
  "What sits above a folder's items: the template library bar (for that folder),
  the mobile notice, and Empty trash (items.trash.views, for the trash). Original: api."
  [item]
  [:<>
   (when (= :library (get-in item [:data :folder-type])) [library-bar item])
   (when platform/mobile? [mobile-notice])])

(defn- folder-content
  "Original: IPi."
  [{:keys [item multiselect-top]}]
  (let [item-id (:item-id item)
        pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        _ (react/use-effect (fn [] (multiselect-views/set-offset! pane-id multiselect-top) js/undefined) #js [pane-id])
        allow-multiselect? (and (<sub :items.state.access/can-move-from? item-id) (not (<sub :red.content-size/mini?)))]
    [drop-zone {:item item :data-wc "folder-content"}
     [:f> shortcuts item-id]
     [scroll-container {:class (css :display :flex :flex-direction :column :position :absolute :top 0 :left 0
                                    :width "100%" :height "100%" :overflow :auto "us-4f9e728c us-4275dd15")
                       :on-scroll (fn [e] (multiselect-views/set-offset! pane-id (- multiselect-top (.. e -target -scrollTop))))}
      [notices item]
      [create/create-row item-id]
      [:div {:class (css :display :flex :flex 1 :flex-direction :column :height :max-content :position :relative)}
       [dnd-container {:item item}
        [grid/folder-items {:folder item :allow-multiselect? allow-multiselect?
                            :class (css :margin-top "12px" :margin-bottom "80px")}]]]]]))

(defn folder
  "Original: JPi."
  [{:keys [section multiselect-top]}]
  [:<>
   (when-let [item-id (:item-id section)]
     (if (<sub ::items/children-loaded? item-id)
       ^{:key item-id} [:f> folder-content {:item section :multiselect-top multiselect-top}]
       ^{:key "loading"} [:<>]))
   [:f> actionbar/action-bar {} [actionbar/help]]])

;; Original: content* :folder (Mqi, main.js:355147). Tabbed folders
;; (loaded-folder-content* by :folder.state.tabbed-layout/display-layout)
;; aren't ported; every folder shows its items (Kqi).
(defmethod content/content* :folder [item _]
  [:<>
   (if (<sub ::items/children-loaded? (:item-id item))
     ^{:key (:item-id item)} [:f> folder-content {:item item}]
     ^{:key "loading"} [:<>])
   [:f> actionbar/action-bar {} [actionbar/help]]])
