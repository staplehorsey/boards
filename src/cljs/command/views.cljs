(ns command.views
  "The command menu (defmod-k): a search box over the registered commands,
  the recent commands, and browsing by category.
  Original: Ili and its parts (main.js:352029-352330, 507261-507507)."
  (:require [app.root.views :as root-views]
            [clojure.string :as str]
            [command.registry :as registry]
            [command.state :as state]
            [common.button :as button]
            [common.clipboard.state]
            [common.elevated :refer [elevated]]
            [common.fancy-input :as fancy-input]
            [common.icon :refer [icon]]
            [common.shortcut :refer [shortcut]]
            [reagent.core :as r]
            [red.clipboard :as clipboard]
            [red.keyboard :as keyboard]
            [red.keyboard.views :as kb]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

;; Whether the pointer moved since the last key press: only then does hovering
;; select an element. Original: lli.
(defonce ^:private pointer-mode? (atom true))

;; ---------------------------------------------------------------------------
;; Dialog

(defn- dialog
  "A modal dialog: a scrim that closes on a click on itself and on escape.
  Original: aY (without the focus trap, bXd)."
  [{:keys [class on-close]} & children]
  (r/with-let [el (atom nil) down-target (atom nil) up-target (atom nil)]
    [:div {:role :dialog :tab-index 0 :aria-modal true
           :ref #(reset! el %)
           :class (cx (css :align-items :flex-start :background-color (v :bg-scrim) :display :flex :height "100%"
                           :justify-content :center :left 0 :outline-style :none :overflow :auto
                           :overscroll-behavior :contain :padding-block "14vh" :padding-inline "16px"
                           :position :absolute :top 0 :width "100%")
                      class)
           :on-mouse-down-capture #(reset! down-target (.-target %))
           :on-mouse-down #(.stopPropagation %)
           :on-mouse-up-capture #(reset! up-target (.-target %))
           :on-click-capture (fn [^js e]
                               (when (and on-close (= @el (.-target e) @down-target @up-target))
                                 (.stopPropagation e)
                                 (on-close e)))}
     (when on-close [kb/bindings {"esc" (fn [] (on-close nil) true)} :modal? true])
     (into [:<>] children)]))

(defn- menu-dialog
  "Original: Hli (with YAj)."
  [{:keys [on-close]} & children]
  [elevated {}
   [dialog {:class (css :position :fixed :align-items :flex-start :justify-items :center :animation :none :z-index 1000
                        :background-color "#0000" "us-f54fc23b")
            :on-close on-close}
    (into [:div {:id state/menu-id
                 :data-wc "command-menu"
                 :class (cx (css :box-shadow "0 6px 8px -1.5px #303f4b1f,0 3px 4px -1px #303f4b14,0 2px 3px -1px #303f4b14,0 1px 2px -.5px #303f4b0a"
                                 :background-color (v :bg-menu-elevated) :border-color (v :border-base-elevated)
                                 :border-width "1px" :border-style :solid :border-radius "6px" :width "500px")
                            (css :margin-inline "16px" :animation :none :padding 0 :flex :none :display :flex
                                 :flex-direction :column :max-height "100%" :position :relative))}]
          children)]])

;; ---------------------------------------------------------------------------
;; Search box

(defn- browse-all-button
  "Original: nli."
  [{:keys [on-click]}]
  [:button {:type :button
            :on-click on-click
            :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1
                            "us-9b995e01")
                       (css :padding-block "4px" :padding-inline "4.5px" :border-radius "4px" :color "#fff"
                            :position :absolute :right "8px" :top "50%" :transform "translateY(-50%)" :display :flex
                            :align-items :center :gap "8px")
                       [(css "&:hover" {:background-color "#79808626"})
                        (css "&:hover" {:background-blend-mode :screen})])}
   [:span "Browse all"]
   [shortcut "enter"]])

(defn- search-box
  "Original: $W.rli."
  [{:keys [on-key-down on-change auto-focus? root-id value on-back show-browse-shortcut? has-items? on-browse-all
           show-back?]}]
  [:div {:class (cx (css :position :relative :background-color (v :bg-cmd-input))
                    (if has-items?
                      (css :border-bottom-color (v :border-base-elevated) :border-bottom-width "1px"
                           :border-bottom-style :solid :border-top-left-radius "6px" :border-top-right-radius "6px")
                      (css :border-radius "6px")))}
   [button/styled-button
    {:on-click on-back
     :variant :borderless
     :class (cx (css :padding 0 :position :absolute)
                (if show-back? (css :left "8px") (css :left 0))
                (if show-back? (css :opacity 1) (css :opacity 0))
                (if show-back? (css :pointer-events :auto) (css :pointer-events :none))
                (css :transition "left,opacity" :transition-duration ".2s" :top "50%" :width "24px" :height "24px"
                     :transform "translateY(-50%)" "us-661a627a"))}
    [icon {:icon :chevron-left-large-16}]]
   [fancy-input/input
    {:auto-focus? auto-focus?
     :placeholder "Search commands…"
     :aria-expanded true
     :value value
     :aria-controls (str root-id "-results")
     :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "16px" :font-weight 400 :line-height 1
                     "us-36903da7")
                (css :color (v :fg-on-color) :width "100%" :padding-top "8px")
                (if show-browse-shortcut? (css :padding-right "80px") (css :padding-right "8px"))
                (css :padding-bottom "8px")
                (if show-back? (css :padding-left "32px") (css :padding-left "14px"))
                (css :min-height "44px" :transition :padding :transition-duration ".2s")
                [(css "&::placeholder" {:color (v :fg-cmd-input-placeholder)})])
     :spell-check false
     :on-change on-change
     :on-key-down on-key-down
     :aria-autocomplete "list"
     :auto-correct "off"}]
   (when show-browse-shortcut? [browse-all-button {:on-click on-browse-all}])])

;; ---------------------------------------------------------------------------
;; Lists

(defn- results
  "Original: $W.wli."
  [{:keys [root-id]} & children]
  [:div {:id (str root-id "-results")
         :class (cx (css :overflow-y :auto :min-height 0 :padding "8px")
                    [(css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar-thumb" {:background-color "oklch(62% .028346 248)"})
                     (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar-thumb" {:border-radius "6px"})
                     (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar-track" {:background-color "#0000"})
                     (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar" {:background-color "#0000"})
                     (css "@supports selector(::-webkit-scrollbar) &::-webkit-scrollbar" {:width "6px"})]
                    (css :--us-scrollbar-thumb "oklch(62% .028346 248)"
                         :scrollbar-color "var(--us-scrollbar-thumb) var(--us-scrollbar-track)" "us-5457e2e9")
                    (css :--us-scrollbar-track :transparent
                         :scrollbar-color "var(--us-scrollbar-thumb) var(--us-scrollbar-track)" :scrollbar-width :thin))}
   (into [:<>] children)])

(defn- section-title
  "Original: $W.xli."
  [& args]
  (let [[{:keys [style class padded?] :or {padded? true}} children]
        (if (map? (first args)) [(first args) (rest args)] [nil args])]
    [:p {:class (cx (css :font-size "12px" :font-weight 700)
                    (when padded? (css :padding "6px"))
                    (css :color "oklch(74% .024853 248)" :line-height "100%" :letter-spacing ".96px"
                         :text-transform :uppercase)
                    class)
         :style style}
     (into [:<>] children)]))

(defn- item-list
  "Original: yli."
  [& children]
  [:div {:on-mouse-leave #(flow/dispatch ::state/reset-selected-item)}
   (into [:<>] children)])

(def ^:private item-title-class
  "Original: $W.uli."
  (css :font-size "15px" :font-weight 500 :line-height 1.2))

(defn- item
  "A selectable row. Original: $W.tli."
  [{:keys [id disabled? selected? type on-click title]} & children]
  (let [highlighted? (and selected? (not disabled?))
        select! (fn [^js e] (flow/dispatch ::state/select-element (state/element-data (.-currentTarget e))))]
    (into [:div {:role :option
                 :data-disabled (boolean disabled?)
                 :on-mouse-enter (fn [e] (when @pointer-mode? (select! e)))
                 :data-type type
                 :on-click (fn [^js e] (when-not disabled? (.stopPropagation e) (.preventDefault e) (on-click)))
                 :data-nav (name id)
                 :id (name id)
                 :class (cx (css :padding-inline "8px" :height "32px" :display :flex :align-items :center :gap "8px"
                                 :user-select :none :position :relative :border-radius "4px" :font-size "15px")
                            (if disabled? (css :cursor :default :opacity ".4") (css :cursor :pointer))
                            (if highlighted?
                              (cx (css :background-color "#fff" :color "oklch(33% .029558 248)")
                                  [(css "& span" {:color "oklch(33% .029558 248)"})])
                              (css :color "#fff")))
                 :on-mouse-move (fn [e] (when (and @pointer-mode? (not selected?)) (select! e)))
                 :aria-disabled disabled?
                 :aria-label title
                 :aria-selected selected?}]
          children)))

(defn- item-icon
  "Original: $W.sli."
  [{icon-name :icon icon* :icon* :keys [icon-style]}]
  (cond
    icon* icon*
    icon-name [icon {:icon icon-name :style icon-style}]
    :else [:div {:class (css :width "20px" :height "20px" "us-5ce2841a")}]))

(defn- command-item
  "Original: zli."
  [{:keys [id title shortcut category] :as cmd} & {:keys [show-category?]}]
  (let [k (keyword id)
        selected? (<sub ::state/selected-element? k)
        disabled? (:disabled? (<sub ::registry/command k))
        highlighted? (and selected? (not disabled?))]
    [item {:id id :disabled? disabled? :selected? selected? :type "command" :title title
           :on-click #(state/invoke-command! k)}
     [item-icon (assoc cmd :selected? highlighted?)]
     [:div {:class (css :display :flex :align-items :baseline :gap "16px")}
      [:span {:class item-title-class} title]
      (when show-category?
        [section-title {:padded? false} (:title (<sub ::registry/category category))])]
     [common.shortcut/shortcut shortcut :class (css :margin-left :auto) :light? highlighted?]]))

(defn- category-item
  "Original: vli."
  [{:keys [title id] icon-name :icon}]
  (let [k (keyword id)
        selected? (<sub ::state/selected-element? k)
        disabled? (:disabled? (<sub ::registry/command k))]
    [item {:id id :disabled? disabled? :selected? selected? :type "category" :title title
           :on-click #(flow/dispatch ::state/push-route [::state/category {:category-id id}])}
     (when icon-name [item-icon {:icon icon-name :selected? (and selected? (not disabled?))}])
     [:span {:class (cx item-title-class (css :margin-right :auto))} title]
     [icon {:icon :chevron-right-12}]]))

(defn- recent-commands
  "Original: Ali."
  [props]
  (let [ids (<sub ::state/recent-command-ids-filtered)]
    (when (seq ids)
      [results props
       [section-title "Recent commands"]
       (into [item-list]
             (for [id ids]
               ^{:key id} [command-item (<sub ::registry/command id) :show-category? true]))])))

(defn- browse-all
  "Original: Cli."
  [props _args]
  [results props
   (into [item-list]
         (for [id (<sub ::registry/browse-all-categories)]
           ^{:key id} [category-item (<sub ::registry/category id)]))])

(defn- category
  "Original: Dli."
  [props {:keys [category-id]}]
  (let [{:keys [title items]} (<sub ::registry/category category-id)]
    [results props
     [section-title title]
     (into [item-list]
           (for [{:keys [id type] :as it} items]
             (if (= :category type)
               ^{:key id} [category-item it]
               ^{:key id} [command-item (<sub ::registry/command id)])))]))

(defn- search-results
  "Original: Fli."
  [{:keys [root-id]}]
  (let [found (<sub ::state/results)]
    (when (seq found)
      [results {:root-id root-id}
       (into [item-list]
             (for [{:keys [id type] :as r} found]
               (if (= :category type)
                 ^{:key id} [category-item (:item r)]
                 ^{:key id} [command-item (:item r) :show-category? true])))])))

;; ---------------------------------------------------------------------------
;; The menu

(defn- sub-now [& args] (apply flow/sub @flow/app-db args))

(defn- open-selected!
  "Original: part of Gli."
  [{:keys [type nav-key]}]
  (if (= "category" type)
    (flow/dispatch ::state/push-route [::state/category {:category-id (keyword nav-key)}])
    (state/invoke-command! (keyword nav-key))))

(defn- on-key-down
  "Original: Gli."
  [^js e]
  (reset! pointer-mode? false)
  (let [k (keyboard/key-name e)
        empty-input? (empty? (.. e -target -value))
        selected (sub-now ::state/selected-element)]
    (cond
      (= "enter" k)
      (if selected (open-selected! selected) (flow/dispatch ::state/start-browse))

      (#{"backspace" "left"} k)
      (when empty-input? (.preventDefault e) (flow/dispatch ::state/pop-route))

      (= "right" k)
      (when (and empty-input? selected) (.preventDefault e) (open-selected! selected))

      (= "down" k)
      (do (.preventDefault e) (flow/dispatch ::state/select-next-element))

      (= "esc" k)
      (when (and (= ::state/recent-commands (sub-now ::state/current-route-id))
                 (sub-now ::state/any-enabled-element-selected?)
                 (str/blank? (sub-now ::state/search-text)))
        (.stopPropagation e) (.preventDefault e)
        (flow/dispatch ::state/reset-selected-item))

      (= "up" k)
      (do (.preventDefault e) (flow/dispatch ::state/select-prev-element)))))

(defn- cmd-menu
  "Original: Ili."
  []
  (r/with-let [root-id (str (gensym "commands"))
               on-mouse-move #(reset! pointer-mode? true)
               _ (do (some-> (clipboard/read-content)
                             (.then #(flow/dispatch :common.clipboard.state/set-clipboard-data %)))
                     (reset! pointer-mode? true)
                     (js/window.addEventListener "mousemove" on-mouse-move))]
    (let [browse-shortcut? (<sub ::state/show-browse-shortcut?)
          [route-id route-args] (<sub ::state/current-route)
          text (<sub ::state/search-text)
          has-items? (if (str/blank? text)
                       (if (= route-id ::state/recent-commands)
                         (seq (<sub ::state/recent-command-ids-filtered))
                         true)
                       (seq (<sub ::state/results)))]
      [menu-dialog {:on-close #(flow/dispatch ::state/close-cmd-menu)}
       [search-box {:auto-focus? true :root-id root-id :value text
                    :on-back #(flow/dispatch ::state/pop-route)
                    :show-browse-shortcut? browse-shortcut?
                    :has-items? (boolean has-items?)
                    :show-back? (<sub ::state/show-back?)
                    :on-browse-all #(flow/dispatch ::state/start-browse)
                    :on-change #(flow/dispatch-sync ::state/search (.. % -target -value))
                    :on-key-down on-key-down}]
       (if (str/blank? text)
         (case route-id
           ::state/recent-commands [recent-commands {:root-id root-id}]
           ::state/browse-all [browse-all {:root-id root-id} route-args]
           ::state/category [category {:root-id root-id} route-args]
           nil)
         [search-results {:root-id root-id}])])
    (finally (js/window.removeEventListener "mousemove" on-mouse-move))))

(defmethod root-views/modal-view* ::state/cmd-menu [_ & _] [cmd-menu])
