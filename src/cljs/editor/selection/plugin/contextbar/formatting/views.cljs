(ns editor.selection.plugin.contextbar.formatting.views
  "The doc page's selection bar: a dark bar over the selected text with the
  marks, link, indent, quote, callout and block type controls, copy and cut,
  and a button that lets go of the selection. Original:
  editor.selection.plugin.contextbar.formatting.views (the
  selection-contextbar-content* method of the formatting plugin,
  main.js:455736), which the page editor draws over its selection.
  The comment button starts a comment on the selected text; the overflow menu
  copies, cuts and pastes (as), copies as Markdown and a link to the block,
  and opens the spelling settings."
  (:require [board.contextbar.views.controls :as c :refer [button divider group wide-divider]]
            [editor.core.state.upd :as upd]
            [board.editor.views :as editor-views]
            [editor.contextbar.state]
            [items.state]
            [page.state]
            [editor.core.state.focus]
            [editor.blockument.comment.state]
            [editor.spelling.settings]
            [editor.core.state.indent]
            [editor.quote.state]
            [editor.core.views.input :as input]
            [editor.selection.dom :as selection-dom]
            [editor.selection.plugin.contextbar.formatting.state :as state]
            [editor.slash.state :as slash]
            [editor.slash.views :as slash-views]
            [common.clipboard.state]
            [reagent.core :as r]
            [uni.core :refer [cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private marks
  [[:b :text-bold-20 "Bold" [c/mod-key "B"]]
   [:i :text-italic-20 "Italic" [c/mod-key "I"]]
   [:s :text-strikethrough-20 "Strikethrough" [c/mod-key c/shift-key "X"]]
   [:code :text-code-inline-20 "Code" [c/mod-key c/shift-key "K"]]
   [:highlight :text-highlight-20 "Highlight" [c/mod-key c/shift-key "H"]]])

(def ^:private quote-icons
  {1 :text-blockquote-20 2 :text-blockquote-2-20 3 :text-blockquote-3-20})

(defn- block-kind
  "The kind of block a block is, as the block type menu names it."
  [block]
  (let [tag (:tag block :p)]
    (if (#{:title} tag) :p tag)))

(defn- shared
  "The value `f` gives for each of `blocks` when it is the same for all
  (else nil)."
  [f blocks]
  (let [vs (set (map f blocks))] (when (= 1 (count vs)) (first vs))))

(defn- placement
  "Where the bar goes: the center of the selection and its top, in the
  coordinates of `container`."
  [^js container]
  (when container
    (let [sel (js/window.getSelection)]
      (when (and sel (pos? (.-rangeCount sel)))
        (let [r (.getBoundingClientRect (.getRangeAt sel 0))
              box (.getBoundingClientRect container)]
          {:center (- (+ (.-left r) (/ (.-width r) 2)) (.-left box))
           :top (- (.-top r) (.-top box))
           :container-width (.-width box)})))))

(def ^:private gap
  "Between the bar and the selection."
  8)

(defn- below-menu-class [] "us-bc7feefa us-63afd5f5 us-e8150d53")

(defn- copy! [cut?]
  (.execCommand js/document (if cut? "cut" "copy")))

(defn- read-clipboard!
  "Calls `then` with what the clipboard holds: {:html :text :files}."
  [then]
  (-> (js/navigator.clipboard.read)
      (.then (fn [items]
               (let [^js item (first items)
                     types (array-seq (some-> item .-types))
                     text-of (fn [t] (if (some #{t} types) (-> (.getType item t) (.then #(.text %))) (js/Promise.resolve nil)))
                     file-of (fn [t] (-> (.getType item t) (.then #(js/File. #js [%] (str "image." (second (re-find #"/(\w+)" t))) #js {:type t}))))
                     images (filter #(clojure.string/starts-with? % "image/") types)]
                 (-> (js/Promise.all #js [(text-of "text/html") (text-of "text/plain") (js/Promise.all (clj->js (map file-of images)))])
                     (.then (fn [[html text files]] (then {:html html :text text :files (vec (array-seq files))})))))))
      (.catch (fn [_] nil))))

(defn- menu-open? [menu] (= menu (<sub :editor.contextbar.state/current-menu)))

(defn- toggle-menu! [^js e object-id menu]
  (.stopPropagation e)
  (flow/dispatch :editor.contextbar.state/toggle-current-menu menu)
  (flow/dispatch :editor.core.state.focus/set-dom-focus object-id true))

(defn- shown
  "The bar itself, placed `at` over the selection of `o`."
  [vk object-id o at {:keys [anchor focus edit! open-link!]}]
  (r/with-let [size (r/atom nil)
               paste-as-open? (r/atom false)
               _ (flow/dispatch :editor.contextbar.state/add-usage object-id)]
    (let [db @flow/app-db
          blocks (state/selection-blocks o anchor focus)
          wrapped? #(upd/wrapped? db o % anchor focus)
          quote-level (or (shared #(:quote-level % 0) blocks) 0)
          callout? (boolean (shared #(pos? (:callout-level % 0)) blocks))
          kind (or (shared block-kind blocks) :p)
          kinds (filterv #((set state/block-kinds) (first %)) slash/kinds)
          [_ title icon] (or (some #(when (= kind (first %)) %) slash/kinds) (first slash/kinds))
          edit (fn [event & args] (edit! (into event args)))
          {:keys [width height]} @size
          ;; Kept inside the page, a margin from its edges.
          left (-> (- (:center at) (/ (or width 0) 2))
                   (min (- (:container-width at) (or width 0) gap))
                   (max gap))
          top (- (:top at) (or height 40) gap)]
      [:div {:class "us-29a0b051 us-a0408afe us-792f39a2 us-a11a835d"
             :style {:left left :top top :visibility (when-not width "hidden")}
             :on-mouse-down #(.preventDefault %)}
       [:menu {:role "menubar" :aria-label "Editor Context Bar"
               :class "preserve-editor-focus us-6dcb5fee us-702cc24b us-3a0e0a1b us-095ad1d2 us-2f55575a us-faac27e1 us-4bff2973 us-a11a835d us-4cda0f7c us-2f32db7d"
               :ref (fn [^js el] (when el
                                   (let [w (.-offsetWidth el) h (.-offsetHeight el)]
                                     (when (not= [w h] [(:width @size) (:height @size)])
                                       (reset! size {:width w :height h})))))}
        [group
         (doall
          (for [[i [mark ic tip shortcut]] (map-indexed vector marks)]
            ^{:key mark}
            [button (cond-> {:icon ic :tooltip tip :shortcut shortcut :active? (wrapped? mark)
                             :on-click #(edit [:editor.core.state.upd/toggle-wrap-selection vk object-id mark])}
                      (zero? i) (assoc :first? true)
                      (= i (dec (count marks))) (assoc :last? true))]))]
        [divider]
        [:div {:class "us-4bff2973"}
         [button {:icon :link-20 :tooltip "Add link" :shortcut [c/mod-key c/shift-key "U"] :with-subopts? true
                  :data-wc "contextbar-link" :on-click (fn [_] (some-> open-link! (apply [])))}]]
        [divider]
        [group
         [button {:icon :text-outdent-20 :tooltip "Decrease indent" :first? true
                  :on-click #(edit [:editor.core.state.indent/dedent-selection vk object-id])}]
         [button {:icon :text-indent-20 :tooltip "Increase indent" :last? true
                  :on-click #(edit [:editor.core.state.indent/indent-selection vk object-id])}]]
        [divider]
        [:div {:class "us-4bff2973"}
         [group
          [button {:icon (quote-icons (min 3 (max 1 quote-level))) :tooltip "Quote" :shortcut [c/mod-key ">"] :first? true
                   :active? (pos? quote-level)
                   :on-click #(edit [:editor.quote.state/update-selection-quote-level vk object-id (if (pos? quote-level) 0 1)])}]
          [c/subopts-toggle {:tooltip (when-not (menu-open? :quote) "Quote styles")
                             :on-click #(toggle-menu! % object-id :quote)}]]
         (when (menu-open? :quote)
           [c/popover {:arrow-pos :top :class (below-menu-class)}
            [:div {:class "us-095ad1d2 us-1599eff6 us-8153fe30 us-2a093bc4" :style {:width (+ 12 (* 30 3))}}
             (for [level [1 2 3]]
               ^{:key level}
               [c/grid-item {:selected? (= level quote-level) :size 30
                             :on-mouse-down (fn [^js e]
                                              (.preventDefault e)
                                              (flow/dispatch :editor.contextbar.state/close-current-menu)
                                              (edit [:editor.quote.state/update-selection-quote-level vk object-id level]))}
                [c/symbol-icon {:icon (quote-icons level) :width 24 :height 24}]])]])]
        [wide-divider]
        [button {:icon :text-callout-20 :tooltip "Callout" :active? callout?
                 :on-click #(edit [::state/set-callout vk object-id (not callout?)])}]
        [wide-divider]
        [:div {:class "us-4bff2973"}
         [button {:raw-contents? true :tooltip "Block type" :with-subopts? true
                  :on-click #(toggle-menu! % object-id :block-type)}
          [:div {:class "us-96652fdc us-2bea69cc us-5e3da284 us-ec038fb5 us-095ad1d2 us-53606eab us-4c8942f4 us-687a0a88 us-44a0e978"}
           [:div {:class "us-3b9c3bea us-07b6637c us-3cab86ec us-bf33847e"}
            [:div {:class "us-095ad1d2 us-18c54492 us-9cdcd02a us-55dfc0f6"}
             [c/symbol-icon {:icon icon :width 20 :height 20 :no-margin? true}]
             [:span title]]]]]
         (when (menu-open? :block-type)
           [c/popover {:arrow-pos :top :class (below-menu-class)}
            [slash-views/panel {:options kinds
                                :selected (first (keep-indexed #(when (= kind (first %2)) %1) kinds))
                                :style {:box-shadow "none"}
                                :on-choose (fn [k]
                                             (edit [:editor.core.state.upd/set-block-tag-across-selection vk object-id k])
                                             (flow/dispatch :editor.contextbar.state/close-current-menu)
                                             (flow/dispatch :editor.core.state.focus/request-focus object-id)
                                             (flow/dispatch :editor.core.state.focus/set-dom-focus object-id true)
                                             (flow/dispatch :editor.selection.dom/sync-selection! object-id)
                                             (flow/dispatch :editor.core.state.focus/set-focus-dom-input-on-update object-id false))}]])]
        [wide-divider]
        [button {:icon :comment-outline-20 :tooltip "Add comment" :shortcut [c/mod-key c/shift-key "M"] :aria-label "Comment"
                 :on-click (fn [_] (flow/dispatch :editor.blockument.comment.state/add-comment vk object-id anchor focus))}]
        [wide-divider]
        [:div {:class "us-4bff2973 us-095ad1d2" :aria-label "overflow"}
         [button {:icon :ellipsis-1-20 :on-click #(toggle-menu! % object-id :overflow)}]
         (when (menu-open? :overflow)
           [c/popover {:arrow-pos :top :size :medium :class (below-menu-class)}
            [:div {:class "us-095ad1d2 us-4c8942f4 us-5610b407" :style {:padding "0 11px"}}
             [c/menu-item {:icon :copy-20 :title "Copy" :shortcut [c/mod-key "C"]
                           :on-click (fn [] (flow/dispatch :editor.contextbar.state/close-current-menu) (copy! false))}]
             [c/menu-item {:icon :markdown-20 :title "Copy as Markdown" :shortcut [c/mod-key c/shift-key "C"]
                           :on-click (fn []
                                       (flow/dispatch :editor.contextbar.state/close-current-menu)
                                       (flow/dispatch ::state/copy-as-markdown vk object-id anchor focus))}]
             [c/menu-item {:icon :link-to-object-20 :title "Copy link to block" :shortcut [c/mod-key c/alt-key c/shift-key "C"]
                           :on-click (fn []
                                       (flow/dispatch :editor.contextbar.state/close-current-menu)
                                       (flow/dispatch ::state/copy-link-to-block vk object-id anchor focus))}]
             [c/menu-item {:icon :cut-20 :title "Cut" :shortcut [c/mod-key "X"]
                           :on-click (fn [] (flow/dispatch :editor.contextbar.state/close-current-menu) (copy! true))}]
             [c/menu-item {:icon :paste-20 :title "Paste" :shortcut [c/mod-key "V"]
                           :on-click (fn []
                                       (flow/dispatch :editor.contextbar.state/close-current-menu)
                                       (read-clipboard! #(edit [::state/paste vk object-id %])))}]
             [:div {:style {:position :relative}
                    :on-mouse-enter (fn []
                                      (reset! paste-as-open? true)
                                      (read-clipboard! #(flow/dispatch :common.clipboard.state/set-clipboard-data %)))
                    :on-mouse-leave #(reset! paste-as-open? false)}
              [c/menu-item {:icon :paste-as-20 :title "Paste as" :selected? @paste-as-open?}]
              [c/symbol-icon {:icon :chevron-right-16 :width 16 :height 16
                              :icon-style {:position :absolute :right 10 :top 7 :color "var(--us-fg-base-elevated-88b39708)" :pointer-events :none}}]
              (when @paste-as-open?
                [c/popover {:style {:position :absolute :left "100%" :top -8 :margin-left 4 :min-width 180}}
                 (let [options (<sub :common.clipboard.state/paste-as-options {:type :editor})]
                   [:div {:class "us-095ad1d2 us-4c8942f4 us-5610b407"}
                    (if (seq options)
                      (for [{:keys [as title icon]} options]
                        ^{:key (str as)}
                        [c/menu-item {:icon icon :title title
                                      :on-click (fn []
                                                  (flow/dispatch :editor.contextbar.state/close-current-menu)
                                                  (edit [::state/paste-as vk object-id as]))}])
                      [c/menu-item {:title "No available paste options"}])])])]
             [:div {:style {:height 1 :margin "6px 10px" :background "rgba(255,255,255,0.12)"}}]
             [c/menu-item {:icon :obj-sliders-vert-20 :title "Spelling settings"
                           :on-click (fn [^js e]
                                       (flow/dispatch :editor.contextbar.state/close-current-menu)
                                       (flow/dispatch :editor.spelling.settings/open))}]]])]
        [wide-divider]
        [button {:icon :close-20 :tooltip "Deselect"
                 :on-click (fn []
                             ;; The editor lets go of the keyboard; the text stays selected.
                             (flow/dispatch :editor.core.state.focus/clear-focus)
                             (flow/dispatch :editor.core.state.focus/set-dom-focus object-id false)
                             (flow/dispatch :editor.contextbar.state/close-current-menu)
                             (some-> js/document .-activeElement .blur))}]]])
    (finally
      (flow/dispatch :editor.contextbar.state/remove-usage object-id))))

(defn bar
  "The bar of the page editor `object-id` in viewport `vk`, over the
  selection, while there is one. `container` is a function giving the element
  the bar is placed in."
  [vk object-id container]
  (let [{cur-id :object-id :keys [anchor focus] :as cur} (when-let [sel (<sub :editor.core.views.input/selection)]
                                                           (merge @selection-dom/current sel))
        _ (<sub :page.state/doc object-id)
        o (when (and (= cur-id object-id) anchor (not= anchor focus) (<sub :editor.core.state.focus/dom-focus? object-id))
            (input/object @flow/app-db vk object-id))
        at (when o (placement (container)))]
    (when at
      [shown vk object-id o at cur])))

(reset! editor-views/page-selection-bar bar)
