(ns board.contextbar.views.color
  "The color palette popover of the context bar and the freehand toolbar, with
  the editor for custom colors. Original: l1f, b1f, X0f, W0f, V0f and the
  color editor controls E0f, G0f, K0f, u0f (main.js:285387-285803)."
  (:require [app.context-menu.views :as context-menu]
            [board.contextbar.views.controls :as c]
            [common.fancy-input :refer [fancy-input]]
            [common.button :refer [styled-button button-icon]]
            [common.elevated :refer [elevated]]
            [common.icon :refer [icon]]
            [common.menu :as menu]
            [common.tooltip]
            [red.color]
            [red.react :as react]
            [reagent.core :as r]
            [theme.model]
            [uni.core :refer [css cx]]))

(def context-menu-layer-id "The element custom color menus open in." context-menu/layer-id)

(defmulti disabled-color?
  "Whether `color` is left out of an object's palette (an empty slot); with
  `text-color?`, of its text color palette. Original: wlh
  (board.contextbar.state)."
  (fn [object _text-color? _color] (get-in object [:data :object-type])))
(defmethod disabled-color? :default [_ _ _] false)
(doseq [t [:mindmap :note :stack]] (defmethod disabled-color? t [_ _ color] (= :white color)))
(doseq [t [:w-slider :w-toggle]] (defmethod disabled-color? t [_ _ color] (contains? #{:white :light-gray} color)))

(defn swatch
  "Original: X0f (with M0f and Q0f, which leaves a disabled color's slot empty)."
  [{:keys [theme color selected? on-click fill-fn disabled? on-context-menu]}]
  (if disabled?
    [:div {:class "us-f8e0cc40 us-0b5f42c2" :on-click #(.stopPropagation %)}]
    (let [name (theme.model/color-name theme color)]
      [c/grid-item {:aria-description name :aria-label name :selected? selected? :on-click on-click
                    :on-context-menu (when on-context-menu
                                       (fn [^js e] (.stopPropagation e) (.preventDefault e) (on-context-menu e color)))}
       [:svg {:class "us-e2682575" :width 22 :height 22 :view-box "0 0 22 22"}
        [:circle {:cx 11 :cy 11 :r 10 :fill (fill-fn theme color) :stroke-width (if selected? 2 1)
                  :style {:stroke (cond selected? "#fff"
                                    (= color :white) "rgba(0,0,0,.15)"
                                    :else "var(--us-border-subtle-elevated-93bac843)")}}]]])))

(def ^:private change-color-tooltip-id (str (gensym "change-color")))

(defn- add-color-button
  "Original: W0f."
  [{:keys [on-click]}]
  [common.tooltip/tooltip {:tooltip "Add custom color" :alignment :top :distance 15}
   [:button {:type :button :on-click on-click
             :class "us-571392bc us-013d0d63 us-089367ae us-095ad1d2 us-18c54492 us-53606eab us-f8e0cc40 us-0b5f42c2 us-776e4857 us-87e7337f"}
    [icon {:icon :add-12 :class "us-7d0a423a us-638377f9" :width 20 :height 20}]]])

;; ---------------------------------------------------------------------------
;; The custom color editor

(defn- track-pointer
  "A pointer-down handler that calls (f event) on the press and as the
  pointer moves, until it is released. Original: A0f."
  [f]
  (fn [^js e]
    (.setPointerCapture (.-currentTarget e) (.-pointerId e))
    (f e)
    (let [stop (atom nil)
          move (fn [^js ev] (.preventDefault ev) (f ev))
          up (fn [^js ev] (.stopPropagation ev) (f ev) (@stop))]
      (reset! stop (fn []
                     (.removeEventListener js/window "pointermove" move)
                     (.removeEventListener js/window "pointerup" up)
                     (.removeEventListener js/window "pointercancel" up)))
      (.addEventListener js/window "pointermove" move)
      (.addEventListener js/window "pointerup" up)
      (.addEventListener js/window "pointercancel" up))))

(defn- pointer-fraction
  "Where the pointer is within element `el`, each of x and y in 0..1.
  Original: w0f."
  [^js e ^js el]
  (when el
    (let [r (.getBoundingClientRect el)
          clamp #(max 0 (min 1 %))]
      {:x (clamp (/ (- (.-clientX e) (.-left r)) (.-width r)))
       :y (clamp (/ (- (.-clientY e) (.-top r)) (.-height r)))})))

(defn- percent [x] (str (* x 100) "%"))

(defn- handle
  "The round marker on a picker. Original: B0f."
  [{:keys [size top left background]}]
  [:div {:class "us-29a0b051 us-638377f9 us-3cbb2c3d us-3d7afaa1"
         :style {:width size :height size :top top :left left :background-color background}}])

(defn- hsv-hex [[h s v]] (red.color/hsv->hex h s v))

(defn- saturation-value-area
  "Saturation across, value up. Original: E0f."
  [{:keys [hsv on-change height]}]
  (let [el (atom nil)]
    (fn [{:keys [hsv on-change height]}]
      (let [[h s v] hsv]
        [:div {:class "us-4bff2973 us-2f55575a"
               :style {:width "100%" :height height}
               :ref #(reset! el %)
               :on-pointer-down (track-pointer
                                 (fn [e]
                                   (when-let [{:keys [x y]} (pointer-fraction e @el)]
                                     (.preventDefault e)
                                     (js/requestAnimationFrame #(on-change [h x (- 1 y)])))))}
         [:div {:class "us-29a0b051 us-4f9e728c us-4275dd15 us-92cab5c4 us-14d2eb58"
                :style {:background (red.color/hsv->hex h 1 1)}}
          [:div {:class "us-29a0b051 us-4f9e728c us-4275dd15 us-334f12c6"}]
          [:div {:class "us-29a0b051 us-4f9e728c us-4275dd15 us-87ae5b35"}]]
         [handle {:size 16 :top (percent (- 1 v)) :left (percent s) :background (hsv-hex hsv)}]]))))

(defn- hue-slider
  "Original: G0f."
  [{:keys [hsv on-change]}]
  (let [el (atom nil)]
    (fn [{:keys [hsv on-change]}]
      (let [[h s v] hsv]
        [:div {:class "us-4bff2973 us-c72b2fa2 us-0ef23542"
               :style {:width "100%"}
               :ref #(reset! el %)
               :on-pointer-down (track-pointer
                                 (fn [e]
                                   (when-let [{:keys [x]} (pointer-fraction e @el)]
                                     (.preventDefault e)
                                     (js/requestAnimationFrame #(on-change [x s v])))))}
         [:div {:class "us-4f9e728c us-4275dd15 us-92cab5c4 us-f42ff686"}]
         [handle {:size 14 :top 8 :left (percent h) :background (red.color/hsv->hex h 1 1)}]]))))

(defn- hex-field-value [hsv] (hsv-hex hsv))

(defn- hex-field
  "A text field of the color's hex code. Original: K0f."
  [{:keys [hsv on-change]}]
  (let [text (r/atom nil)]
    (fn [{:keys [hsv on-change]}]
      [fancy-input {:size :xs
                    :placeholder "Hex"
                    :value (or @text (hex-field-value hsv))
                    :on-key-down (fn [^js e] (when-not (= "Escape" (.-key e)) (.stopPropagation e)))
                    :on-copy #(.stopPropagation %)
                    :on-cut #(.stopPropagation %)
                    :on-paste #(.stopPropagation %)
                    ;; Typed text stays until it makes a color, which shows as its hex code.
                    :on-change (fn [^js e]
                                 (let [v (.. e -target -value)
                                       parsed (red.color/parse-hex v)]
                                   (reset! text (if parsed nil v))
                                   (when parsed (on-change parsed))))}])))

(defn- eyedropper-button
  "Picks a color from the screen. Original: u0f (with r0f)."
  [{:keys [on-change]}]
  [common.tooltip/tooltip {:tooltip "Pick from screen" :alignment :top :distance 8}
   [styled-button {:variant :borderless :size :xs :style {:width 28 :height 28}
                   :on-click (fn [^js e]
                               (.preventDefault e)
                               (-> (js/EyeDropper.)
                                   .open
                                   (.then (fn [^js result] (when-let [parsed (red.color/parse-hex (.-sRGBHex result))] (on-change parsed))))
                                   (.catch (fn [^js err] (when-not (= (.-code err) js/DOMException.ABORT_ERR) (throw err))))))}
    [button-icon :eye-dropper-16]]])

(def ^:private inline-color-edit-id (str (gensym "inline-color-edit")))

(defn- color-editor
  "The hue, saturation, value and hex editor of a custom color. Changes go
  to `on-change` as they are made; Cancel restores the color it started with.
  Original: V0f."
  [{:keys [theme color-key on-change on-save on-cancel]}]
  (r/with-let [initial (let [[h s v] @(red.color/->hsva (theme.model/csscol theme color-key))] [h s v])
               hsv (r/atom initial)
               set-hsv! (fn [new-hsv] (reset! hsv new-hsv) (on-change color-key new-hsv))]
    [elevated {}
     [:div {:id inline-color-edit-id :class "us-6dcb5fee us-65cc9983 us-b4769e21 us-14d2eb58"}
      [saturation-value-area {:hsv @hsv :on-change set-hsv! :height 80}]
      [hue-slider {:hsv @hsv :on-change set-hsv!}]
      [:div {:class "us-4976c5c0 us-c90fa100 us-bf33847e us-6c270698 us-51d51b3e us-3cab86ec us-0ef23542 us-55dfc0f6"}
       [:div {:class "us-095ad1d2 us-18c54492 us-fb929093"}
        (when (exists? js/window.EyeDropper) [eyedropper-button {:on-change set-hsv!}])
        [hex-field {:hsv @hsv :on-change set-hsv!}]]]
      [:footer {:class "us-095ad1d2 us-e86e1d3e us-201f068d"}
       [styled-button {:size :xs :on-click (fn [^js e] (.stopPropagation e) (on-cancel color-key initial))} "Cancel"]
       [styled-button {:variant :primary :tint :green :size :xs :on-click (fn [^js e] (.stopPropagation e) (on-save))} "Save"]]]]))

;; ---------------------------------------------------------------------------
;; The palette

(defmethod context-menu/context-menu* ::custom-color [{:keys [props]}]
  ;; Original: context-menu* :board.contextbar.views.color/custom-color.
  (let [{:keys [on-edit on-delete]} props]
    [:<>
     [menu/menu-item {:title "Edit color" :icon :pen-outline-20 :on-click (fn [^js e] (.preventDefault e) (on-edit))}]
     [menu/menu-item {:title "Delete color" :icon :delete-outline-20 :danger? true
                      :on-click (fn [^js e] (.preventDefault e) (on-delete))}]]))

(defn palette
  "A popover of color swatches; picking one calls `on-change` (and `on-close`).
  With `can-add?` it ends with the add color button, and the theme's custom
  colors follow the others; `on-color-create` makes a custom color (returning
  its key), `on-color-update` changes one's hsv color and `on-color-delete`
  deletes it. Original: l1f (with b1f)."
  [{:keys [id theme colors active-color fill-fn on-change can-add? disabled-colors visible? arrow-pos class style
           on-close on-edit-start on-edit-cancel on-color-create on-color-update on-color-delete on-context-menu]
    :or {fill-fn theme.model/csscol visible? true}}]
  (r/with-let [editing (r/atom nil)]
    (when-not visible? (when @editing (js/setTimeout #(reset! editing nil))))
    (let [disabled (set disabled-colors)
          custom (set (theme.model/custom-color-keys theme))
          [plain customs] ((juxt remove filter) custom colors)
          can-add? (and can-add? on-color-create (< (count (theme.model/custom-color-keys theme)) 40))
          editing-key (:key @editing)
          add! (fn [^js e]
                 (.stopPropagation e)
                 (.preventDefault e)
                 (when on-edit-start (on-edit-start))
                 (when-let [k (on-color-create active-color)]
                   (on-change k)
                   (reset! editing {:key k :new? true})))
          swatch* (fn [color]
                    ^{:key (or color :none)}
                    [swatch {:theme theme :color color :selected? (= color active-color) :fill-fn fill-fn
                             :disabled? (contains? disabled color)
                             :on-context-menu (when (and on-context-menu (custom color))
                                                (fn [e color]
                                                  (on-context-menu e color
                                                                   {:on-edit (fn []
                                                                               (when on-edit-start (on-edit-start))
                                                                               (reset! editing {:key color :new? false}))})))
                             :on-click (fn [] (on-change color) (when on-close (on-close)))}])]
      [c/popover {:id id :visible? visible? :arrow-pos arrow-pos
                  :class (cx class "us-6dcb5fee us-bf33847e" (when editing-key "us-ee7f8558 us-a901bf3e"))
                  :style style}
       (if editing-key
         ^{:key editing-key}
         [color-editor {:theme theme :color-key editing-key
                        :on-change on-color-update
                        :on-save (fn []
                                   (reset! editing nil)
                                   (when (and (= editing-key active-color) on-close) (on-close)))
                        :on-cancel (fn [k initial]
                                     (when on-edit-cancel (on-edit-cancel))
                                     (if (:new? @editing)
                                       (when on-color-delete (on-color-delete k))
                                       (when on-color-update (on-color-update k initial)))
                                     (reset! editing nil))}]
         [:div {:class "us-4bff2973 us-14d2eb58" :data-tooltip-id change-color-tooltip-id}
          [:div {:class "us-4976c5c0 us-79e5b02a" :style {:grid-template-columns "repeat(4, 0fr)"}}
           (for [color plain] (swatch* color))
           (when (and can-add? (empty? customs)) [add-color-button {:on-click add!}])]
          (when (seq customs)
            [:<>
             [:div {:class "us-2c33afc4 us-0e0f8739 us-4b87eabf us-3313a485"}]
             [:div {:class "us-4976c5c0 us-79e5b02a" :style {:grid-template-columns "repeat(4, 0fr)"}}
              (for [color customs] (swatch* color))
              (when can-add? [add-color-button {:on-click add!}])]])])])
    (finally (reset! editing nil))))
