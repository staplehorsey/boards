(ns editor.spelling.hover-menu.views
  "The menu over a misspelled word: a bar above it with its suggestions, and
  buttons to add it to the dictionary and to choose the language. Original:
  editor.spelling.hover-menu.views (awi, main.js:358065) and the languages
  settings (editor.spelling.settings)."
  (:require [app.context-menu.state]
            [app.context-menu.views :as context-menu]
            [board.contextbar.views.controls :as c]
            [common.menu :as menu]
            [editor.spelling.hover-menu.state]
            [editor.spelling.packs :as packs]
            [editor.spelling.state :as spelling]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private max-suggestions 3)

(defn show!
  "Opens the menu of the mistake `mistake` ({:vk :editor-id :block-id :start
  :end :text :rect})."
  [mistake]
  (flow/dispatch :editor.spelling.hover-menu.state/set-active-mistake mistake))

(defn close! [] (flow/dispatch :editor.spelling.hover-menu.state/set-active-mistake nil))

(defonce ^:private close-timer (atom nil))

(defn cancel-close! [] (some-> @close-timer js/clearTimeout) (reset! close-timer nil))

(defn schedule-close!
  "Closes the menu shortly, unless the pointer gets to it."
  []
  (cancel-close!)
  (when (some? (flow/sub @flow/app-db :editor.spelling.hover-menu.state/active-mistake))
    (reset! close-timer (js/setTimeout close! 600))))

(defn show-languages!
  "Opens the spelling settings (the languages) beside element `el`."
  [^js el]
  (let [r (.getBoundingClientRect el)]
    (flow/dispatch :app.context-menu.state/show-context-menu ::languages
                   {:rect {:x (.-x r) :y (.-y r) :width (.-width r) :height (.-height r)}
                    :position :bottom-right :vertical-distance 4})))

(defn bar
  "The bar over the active mistake, if any: centred over the word, a button
  for each suggestion, then adding the word and the languages. Original: awi."
  []
  (when-let [{:keys [vk editor-id block-id start end text rect]} (<sub :editor.spelling.hover-menu.state/active-mistake)]
    (let [options (take max-suggestions (spelling/suggestions text))
          x (+ (:x rect) (/ (:width rect) 2))]
      [:div {:data-wc "spelling-hover-menu"
             :on-mouse-enter cancel-close!
             :on-mouse-leave schedule-close!
             :style {:position :fixed :left x :top (- (:y rect) 8) :transform "translate(-50%, -100%)" :z-index 500}}
       ;; The editor's context bar (as the selection's formatting bar), a divider between the words.
       [:menu {:role "menubar" :aria-label "Editor Context Bar"
               :class "preserve-editor-focus us-6dcb5fee us-702cc24b us-3a0e0a1b us-095ad1d2 us-2f55575a us-faac27e1 us-4bff2973 us-a11a835d us-4cda0f7c us-2f32db7d"
               :style {:margin 0}}
        [:div {:class "us-095ad1d2 us-d568c145"}
         (if (empty? options)
           [c/button {:disabled? true :text "No suggestions"}]
           (into [:<>]
                 (for [[i option] (map-indexed vector options)
                       el [(when (pos? i) ^{:key (str "divider-" i)} [c/divider])
                           ;; (:text: the original's padded words, ttd.)
                           ^{:key option}
                           [c/button {:tooltip "Replace" :shortcut [(inc i)] :text option
                                      :on-click #(flow/dispatch :editor.spelling.hover-menu.state/replace-mistake
                                                                vk editor-id block-id start end option)}]]
                       :when el]
                   el)))
         [c/divider]
         [c/button {:icon :add-to-dictionary-20 :tooltip "Add to dictionary"
                    :on-click (fn [_]
                                (close!)
                                (flow/dispatch :editor.spelling.state/add-user-word editor-id text))}]
         [c/button {:icon :obj-sliders-vert-20 :tooltip "Settings"
                    :on-click (fn [e]
                                (close!)
                                (show-languages! (.-currentTarget e)))}]]]])))

(defmethod context-menu/context-menu* ::languages
  [_]
  (let [current (spelling/current-language)]
    (into [:<>]
          (for [[code {:keys [name]}] (sort-by (comp :name val) packs/packs)]
            ^{:key code}
            [menu/menu-item {:title name :icon (when (= code current) :check-20)
                             :on-click #(flow/dispatch :editor.spelling.state/set-language code)}]))))
