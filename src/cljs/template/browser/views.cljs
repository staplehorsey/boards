(ns template.browser.views
  "The template browser's dialog: a search field and the ways to look at the
  templates down the left, the templates (or a template) at the right. Original:
  template.browser.views (lfj, hfj, hej, Gej, Fej, Cej, Aej, Zej with the
  preview multimethod Yej; main.js:378100-379300).
  The left lists: Suggested, the user's own templates (the workspace's:
  \"My boards\"), All, and the categories the templates belong to, each when
  it has any templates (the user's always); My templates opens the library."
  (:require [app.root.views :as root-views]
            [board.template.state :as template-state]
            [clojure.string :as str]
            [common.button :as button]
            [common.dialog :as dialog]
            [common.elevated :as elevated]
            [common.fancy-input :as fancy-input]
            [common.icon :as icon]
            [common.masked-text :refer [masked-text]]
            [common.tooltip :refer [tooltip]]
            [red.keyboard.views :as kb]
            [reagent.core :as r]
            [template.browser.model :as model]
            [template.browser.preview :as preview]
            [template.browser.state :as state]
            [template.views.card :as card]
            [red.content-size]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- search-query! [text]
  (flow/dispatch ::state/set-query (if (str/blank? text) {:type :suggested} {:type :search :query text})))

(defn- search-form
  "Original: efj."
  [input-ref]
  (let [query (<sub ::state/query)
        searching? (<sub ::state/searching?)
        clear! (fn []
                 (flow/dispatch ::state/track-search-clear)
                 (flow/dispatch ::state/set-query {:type :suggested})
                 (some-> @input-ref .focus))]
    [elevated/elevated {}
     [:form {:class "us-a7b331c0 us-f00e74e5 us-29a0b051 us-2c0f3c06 us-73529b0e us-7cf65533"
             :on-submit #(.preventDefault %)}
      [kb/bindings {"defmod-l" (fn [e] (.preventDefault e) (some-> @input-ref .focus) true)}]
      [:div {:class (css :position :relative)}
       [:label
        [:span {:class "us-28e93414"} "Search templates"]
        [:div {:class "us-8a0c13ce us-4becb36e"}
         [icon/icon {:icon :search-16 :class "us-af668d18" :style {:left "10px"}}]
         [fancy-input/input {:ref #(reset! input-ref %) :auto-complete "off" :placeholder "Search templates" :spell-check false
                             :value (if searching? (:query query) "")
                             :data-fancy-input true
                             :class (cx "us-37610ffd us-0f159064 us-085988c6 us-e51e4172 us-88d1b646 us-86e79ae0 us-80ff035a us-4a6cf3b1 us-571392bc us-4c18133e"
                                        (when searching? "us-700559f8"))
                             :on-change #(search-query! (.. % -target -value))
                             :on-key-down (fn [^js e]
                                            (when (= "Escape" (.-key e))
                                              (when searching? (.stopPropagation e) (.preventDefault e) (clear!))))}]]]
       (when searching?
         [tooltip {:tooltip "Clear" :shortcut ["Esc"] :alignment :top}
          [button/styled-button {:variant :borderless :tint :neutral :size :tiny :aria {:label "Clear Search"}
                                 :class "us-7c5ecf85 us-ee7f8558 us-29a0b051 us-7f9f5537 us-01934d71 us-94c807fc us-e1231642"
                                 :on-click clear!}
           [button/button-icon :close-16]]])]]]))

(defn- nav-button
  "A choice on the left. `query` is what it asks for; without one it stands for
  the current query, so it shows when that has results. `on-click` is what it
  does, instead of asking for `query`. Original: Xdj."
  [{:keys [query selected? icon label always? on-click class bare?]}]
  (let [empty? (empty? (<sub ::state/results query))]
    (when (or always? (not empty?))
      [(if bare? :<> :li)
       [:button {:type :button
                 :class (cx "us-86e79ae0 us-571392bc us-bf33847e us-089367ae us-4c18133e us-b725767e us-e27931f9 us-8dde0e83 us-566b21a4 us-4bff2973 us-968353c9 us-4286499f"
                            (if selected? "us-be10ada7" "us-75801d75 us-e2e9a420")
                            class)
                 :on-click (or on-click
                               (fn []
                                 (flow/dispatch ::state/set-query query)
                                 (flow/dispatch ::state/track-filter query)))}
        icon
        [masked-text {:class "us-e29f9345"} [:span label]]]])))

(def ^:private sparkles
  [:svg {:height 16 :width 16 :class (css :left "10px" :top "8px" :position :absolute)}
   (for [[i d] (map-indexed vector ["M2 0L3 2L2 4L4 3L6 4L5 2L6 0L4 1L2 0Z" "M12 0L13 2L12 4L14 3L16 4L15 2L16 0L14 1L12 0Z"
                                    "M12 10L13 12L12 14L14 13L16 14L15 12L16 10L14 11L12 10Z"])]
     ^{:key i} [:path {:d d :fill "currentColor" :style {:color "var(--us-fg-icon-purple-subtle-elevated-69570ab3)"}}])
   (for [[i d] (map-indexed vector ["M8.94 4.94L6.29 7.59L8.41 9.71L11.06 7.06L8.94 4.94Z" "M5.59 8.29L0 13.88L2.12 16L7.71 10.41L5.59 8.29Z"])]
     ^{:key (str "b" i)} [:path {:d d :fill "currentColor" :style {:color "var(--us-fg-icon-purple-elevated-6353cd0a)"}}])])

(defn- nav-icon [icon-name size left top]
  [icon/icon {:icon icon-name :class (css :position :absolute :color (v :fg-subtler-elevated))
              :style {:left left :top top}}])

(defn- nav
  "Original: hej."
  [heading-id]
  (let [{:keys [type] :as query} (<sub ::state/query)
        searching? (<sub ::state/searching?)
        selected? #(= % type)]
    [elevated/elevated {}
     [:nav {:class "us-2f32db7d us-70486abe us-095ad1d2 us-f24a24a4 us-d98ead1f us-14d2eb58 us-4bff2973 us-73529b0e us-601513f5"}
      [:div {:class "us-bf33847e us-095ad1d2 us-687a0a88 us-4c8942f4 us-0e160099 us-1f455b90 us-568eba7c us-3e58f75b us-bdc7a691"}
       [:h1 {:id heading-id :class "us-28e93414"} "Templates"]
       [:ul {:class "us-e5b45d24 us-095ad1d2 us-4c8942f4 us-fb929093"}
        [nav-button {:query {:type :suggested} :selected? (selected? :suggested) :icon sparkles :label "Suggested"}]
        [nav-button {:query {:type :workspace} :selected? (selected? :workspace) :always? true
                     :icon [nav-icon :building-20 20 "8px" "6px"] :label (<sub ::state/workspace-name)}]]
       [:ul {:class "us-687a0a88 us-e5b45d24 us-a9d02b25"}
        [nav-button {:query {:type :all} :selected? (or (selected? :all) searching?)
                     :icon [nav-icon :examples-16 16 "10px" "8px"] :label "All"}]
        (for [[category name] model/categories]
          ^{:key category}
          [nav-button {:query {:type category} :selected? (selected? category) :icon [nav-icon :examples-16 16 "10px" "8px"] :label name}])]
       [:div
        [nav-button {:icon [nav-icon :template-20 20 "7px" "6px"] :label "My templates" :bare? true
                     :class "us-013d0d63 us-944c8835"
                     :on-click #(flow/dispatch ::state/close-and-go-to-library)}]]]]]))

(defn- heading
  "Original: Dej."
  []
  (let [query (<sub ::state/query)
        searching? (<sub ::state/searching?)
        file-type (when (<sub ::state/importing?) (<sub ::state/selected-file-type-name))]
    [:h2 {:class (cx "us-745cd6b7" (if searching? "us-41de6933" "us-68b53c54") "us-f24a24a4 us-e99d3d96 us-b5fa13ba")}
     (model/heading query (<sub ::state/workspace-name))
     (when (and file-type (not searching?))
       [:span {:class "us-41de6933"} " for " file-type "s"])]))

(defn- no-results
  "What the results say when there are none. Original: Aej with uej."
  [query]
  (let [workspace? (= :workspace (:type query))
        importing? (<sub ::state/importing?)
        file-type (when importing? (<sub ::state/selected-file-type-name))]
    [:div {:class "us-18c54492 us-095ad1d2 us-4c8942f4 us-687a0a88 us-53606eab us-2e03a2ec us-b450bb35"}
     [:img {:alt "" :class (cx "us-697757cf us-9a3e980a us-211be567 us-b5fa13ba" (if workspace? "us-f62f1040" "us-08310b5b"))
            :src (if workspace?
                   "/s/images/no-workspace-template-results_77aa37ec3f2a54d5059183b490614d0f.svg"
                   "/s/images/no-template-results_46436b0e78366362c8dfbc09e94b18a2.svg")}]
     [:h2 {:class (cx "us-745cd6b7 us-68b53c54" (if workspace? "us-a1a1a7d2 us-b42d34e0" "us-a1a1a7d2 us-b42d34e0"))}
      (if workspace?
        "Save time with custom templates"
        [:<> "Looks like we don’t have a" " " (when file-type (str file-type " ")) "template for that yet."])]
     (when workspace?
       [:p {:class "us-ebb68fdf us-1c24e0d2 us-211be567 us-e73a3883 us-e2790c1f us-4286499f"}
        "Speed up your workflow and create consistency across teams and projects with shared templates."])
     (when importing?
       ;; Original: wej: the button only tracks the click.
       [button/styled-button {:variant :primary :tint :blue :size :m :class "us-4b55d990"
                              :on-click #(flow/dispatch ::state/track-button-click {:name :browse-all-templates})}
        "Browse all templates"
        [icon/icon {:icon :arrow-right-up-20 :class "us-d8a316bb us-8c2290b0 us-2d94d47d us-2166b37c us-670fd9d6"}]])
     (when workspace?
       [button/styled-button {:variant :primary :tint :blue :size :m :href "https://legacy.invalid/learn/themes/templates"
                              :target "_blank" :class "us-4b55d990"
                              :on-click #(flow/dispatch ::state/track-button-click {:name :how-to-make-templates})}
        "How to make templates"
        (when-not importing?
          [icon/icon {:icon :arrow-right-up-20 :class "us-d8a316bb us-8c2290b0 us-2d94d47d us-2166b37c us-670fd9d6"}])])]))

(defn- results
  "Original: Gej with Fej and Cej."
  []
  (let [query (<sub ::state/query)
        templates (<sub ::state/results)
        none? (empty? templates)]
    [:div {:class (cx "us-687a0a88 us-0e160099 us-35c5e6ca" (when none? "us-095ad1d2 us-4c8942f4"))}
     [:div {:class (cx "us-3b8d60a3 us-939fce33" (when none? "us-095ad1d2 us-687a0a88 us-4c8942f4"))}
      [heading]
      (if none?
        [no-results query]
        (into [:ol {:class "us-4976c5c0 us-7cb9f7b5 us-76b83c61 us-f705d240 us-e5b45d24 us-4286499f"}]
              (map (fn [template]
                     ^{:key (:item-id template)}
                     [card/card {:template template :size :large
                                 :on-use #(flow/dispatch ::state/use-template {:template-id (:item-id %)})
                                 :on-preview #(flow/dispatch ::state/preview-template (:item-id %))}]))
              templates))]]))

(defn- content
  "Original: hfj's right side (square corners in a narrow window)."
  [narrow?]
  [:div {:class (cx "us-751e041e" (if narrow? "us-82917c88 us-369d128d" "us-6da181b5 us-447a57a7")
                    "us-8f980825 us-31c70bdf us-ca36272f us-095ad1d2 us-687a0a88 us-14d2eb58")}
   (if-let [template (<sub ::state/template-to-preview)]
     ^{:key (:item-id template)} [preview/preview template]
     [results])])

(defn- browser
  "Original: lfj."
  [{:keys [source file-id template-id parent-id title]}]
  (r/with-let [input-ref (atom nil)
               heading-id (str (gensym "templates-hd"))
               _ (flow/dispatch ::state/init {:source source :file-id file-id :template-id template-id :parent-id parent-id :title title})]
    ;; A window under 700px high gets less room above and below; under 700px wide, the whole
    ;; window. Original: lfj with Tdj and Udj (kept by Vdj on resize).
    (let [{:keys [width height]} (<sub :red.content-size/viewport-size)
          short? (and height (< height 700))
          narrow? (and width (< width 700))]
      [dialog/dialog {:class (cx (css :align-items :stretch)
                                 (when-not narrow? (css :padding-inline "50px"))
                                 (cond narrow? (css :padding-top 0) short? (css :padding-top "50px") :else (css :padding-top "100px"))
                                 (cond narrow? (css :padding-bottom 0) short? (css :padding-bottom "24px") :else (css :padding-bottom "100px"))
                                 (css :z-index 1000))
                      :aria-labelledby heading-id
                      :on-close #(flow/dispatch ::state/close)}
       [:div {:data-wc "template-browser-modal"
              :class (cx "us-6dcb5fee" (if narrow? (css :border-radius 0) "us-702cc24b")
                         "us-03523a7e us-095ad1d2 us-df165ba3 us-07238786 us-316765f2 us-4bff2973 us-4286499f us-601513f5")}
        [button/styled-button {:variant :borderless :tint :neutral :size :tiny :aria {:label "Close"}
                               :class "us-4c18133e us-ee7f8558 us-29a0b051 us-6606ab67 us-ea6e939e us-ff67b874 us-41de6933 us-099c6220 us-7cf65533"
                               :on-click #(flow/dispatch ::state/close)}
         [button/button-icon :close-16]]
        [search-form input-ref]
        [content narrow?]
        [nav heading-id]]])))

(defmethod root-views/modal-view* ::template-state/template-dialog [_ args] [browser args])
