(ns board.contextbar.views.controls
  "The context bar's building blocks: buttons, button groups, dividers, the
  popover menus and their items.

  Class lists are the original's atomic classes, pinned as strings: these
  components are compiled from css forms whose classes the original resolved
  ahead of time (the `$W.Z` lists in the bundle)."
  (:require [common.icon :refer [icon]]
            [common.shortcut]
            [common.tooltip :refer [tooltip]]
            [red.react :as react]
            [reagent.core]
            [uni.core :refer [css cx]]))

;; The bar's screen position, for menus that open above or below it. Original: $0.
(defonce context (react/create-context "context-bar" nil))

(def mod-key (if common.shortcut/mac? "⌘" "Ctrl"))
(def shift-key (if common.shortcut/mac? "⇧" "Shift"))
(def alt-key (if common.shortcut/mac? "⌥" "Alt"))

(defn theme-var
  "A context bar theme color as a css var with its dark default. Original: kK."
  [k]
  (str "var(--" (name k) ","
       (case k
         :selected "oklch(58% 0.230702 301)"
         :selected-hover "oklch(51% 0.255129 301)"
         :subopts "oklch(72% 0.154803 301)")
       ")"))

(defn prevent-default [^js e] (.preventDefault e))
(defn- stop-all [^js e] (.preventDefault e) (.stopPropagation e))

(defn toggle-on-click
  "Opens `open?` on a click; the next click anywhere closes it (a click on
  the toggle itself goes no further, so it doesn't reopen), and with
  :hide-on-escape? so does Escape. :on-show and :on-hide run as it opens and
  closes. Original: $W.iQ ($W.hQ)."
  [^js e open? & {:keys [hide-on-escape? on-show on-hide]}]
  (.stopPropagation e)
  (when-not @open?
    (let [toggle (.-currentTarget e)
          listeners (atom nil)
          done (fn []
                 (reset! open? false)
                 (when on-hide (on-hide))
                 (doseq [[type f] @listeners] (js/document.removeEventListener type f true)))
          on-click (fn [^js ev]
                     (when (and toggle (.contains toggle (.-target ev))) (.stopPropagation ev))
                     (done))
          on-key (fn [^js ev]
                   (when (= "Escape" (.-key ev)) (.stopPropagation ev) (done)))]
      (reset! open? true)
      (when on-show (on-show))
      (reset! listeners (cond-> [["click" on-click]] hide-on-escape? (conj ["keydown" on-key])))
      (js/setTimeout #(doseq [[type f] @listeners] (js/document.addEventListener type f true))))))

(defn show-popup!
  "Opens `open-` until a click outside the element `id` (a click on the
  toggle itself also closes it) or Escape. Clicks within the elements with
  the ids `:also-inside`, popups opened from this one, don't close it.
  Original: kQ."
  [^js e open- id & {:keys [also-inside]}]
  (when-not @open-
    (let [toggle (some-> e .-currentTarget)
          listeners (atom nil)
          close! (fn []
                   (reset! open- false)
                   (doseq [[type f] @listeners] (js/document.removeEventListener type f true)))
          on-click (fn [^js ev]
                     (let [target (.-target ev)]
                       (cond
                         (and toggle (.contains toggle target)) (do (.stopPropagation ev) (close!))
                         (some-> (js/document.getElementById id) (.contains target)) nil
                         (some #(some-> (js/document.getElementById %) (.contains target)) also-inside) nil
                         :else (close!))))
          on-key (fn [^js ev] (when (= "Escape" (.-key ev)) (.preventDefault ev) (.stopPropagation ev) (close!)))]
      (reset! open- true)
      (add-watch open- ::popup (fn [_ _ _ open?] (when-not open? (remove-watch open- ::popup) (close!))))
      (reset! listeners [["click" on-click] ["keydown" on-key]])
      (js/setTimeout #(doseq [[type f] @listeners] (js/document.addEventListener type f true))))))

(defn keys-label
  "Keyboard keys as chips. Original: $W.QP (elevated)."
  [ks & {:keys [class]}]
  (into [:span {:class (cx "us-6065b53b us-670fd9d6 us-ed62e57f us-160008ad us-3cab86ec" class)}]
        (map-indexed (fn [i k]
                       [:span {:class (cx "us-7dd0eaa3 us-6065b53b us-18c54492 us-53606eab us-27cab0d2 us-b450bb35 us-8b5799ee us-eb5fbc83"
                                          (when (pos? i) "us-2166b37c")
                                          "us-4b98a5d9 us-a78e479b us-a29ad855")}
                        [:span {:class "us-e56d58ed"} k]])
                     ks)))

(defn symbol-icon
  "An icon framed at `width`×`height` (default 28). Original: std.
  `no-margin?` stands for an icon-class setting :margin, which the original's
  class merge lets override :margin-inline."
  [{:keys [icon-class icon-style width height no-margin?] :as props}]
  [icon {:icon (:icon props)
         :class (cx (css :color "#fff") (when-not no-margin? (css :margin-inline "2px")) icon-class)
         :style icon-style
         :width (or width 28) :height (or height 28)}])

(defn- subopts-mark
  "The corner triangle on buttons that open more options."
  [color]
  [:div {:class "us-29a0b051 us-26a9bd97 us-f3590298 us-ca42b80d us-283d41e5 us-b6e1a139"
         :style {:background (or color (theme-var :subopts))}
         :aria-hidden true}])

(defn button
  "A context bar button. Original: UQ."
  [{:keys [aria-label disabled? tooltip shortcut active? icon-style subopts-color last? force-tooltip?
           width type icon data-wc on-click style omit-group-separator? in-group? class first?
           with-subopts? raw-contents? tooltip-args label value text]}
   & children]
  (let [separator? (and in-group? (not first?) (not omit-group-separator?))
        btn [:button {:class (cx "us-f24a24a4 us-7c5ecf85" (css :margin-right 0)
                                 (when-not disabled? "us-089367ae")
                                 "us-4bff2973"
                                 (when separator? "us-964186a3 us-31c70bdf us-ca36272f")
                                 "us-095ad1d2 us-53606eab us-18c54492"
                                 (if disabled? "us-2b68105a" "us-31dca1a2")
                                 "us-968353c9 us-46d770c6"
                                 (when-not disabled? (if active? "us-98066a82" "us-e2e9a420"))
                                 (when active? "us-b522edd0")
                                 (if in-group?
                                   (cx (when first? "us-00322685 us-e50f7770") (when last? "us-4529f0b1 us-cd356e9f"))
                                   "us-571392bc")
                                 class)
                      :style (merge {:width (or width (when (and icon (not raw-contents?) (not in-group?)) 30))}
                                    (when active?
                                      {"--contextbar-option-selected-bg" (theme-var :selected)
                                       "--contextbar-option-selected-hover-bg" (theme-var :selected-hover)})
                                    style)
                      :type (or type :button)
                      :aria-label (some-> aria-label name)
                      :data-wc data-wc
                      :on-mouse-down stop-all
                      :on-click (when (and on-click (not disabled?))
                                  (fn [e] (prevent-default e) (on-click e)))}
             (cond
               ;; Words, padded (:text), with a small title over them for the menus that name
               ;; what they set (:label over :value: State, Arrow). Original: ttd.
               (or label text)
               [:div {:class "us-96652fdc us-2bea69cc us-5e3da284 us-ec038fb5 us-095ad1d2 us-53606eab us-4c8942f4 us-687a0a88 us-44a0e978"}
                (when label [:div {:class "us-198bc14e us-e1047899 us-b7c14dac us-013d0d63"} label])
                [:div {:class "us-3b9c3bea us-07b6637c us-3cab86ec us-bf33847e"} (if label value text)]]
               raw-contents? (into [:span {:class "us-e56d58ed"}] children)
               icon [symbol-icon {:icon icon
                                  :icon-class (cx (if active? (css :color (v :fg-on-color)) (css :color (v :fg-base-elevated)))
                                                  (when-not in-group? (css :margin 0 :flex-shrink 0)))
                                  :no-margin? (not in-group?)
                                  :icon-style icon-style :width width :height width}]
               :else (into [:span {:class "us-e56d58ed"}] children))
             (when with-subopts? [subopts-mark subopts-color])]]
    (if (or force-tooltip? (not disabled?))
      [common.tooltip/tooltip (merge {:tooltip tooltip :shortcut shortcut :alignment :top :distance 15}
                                     tooltip-args)
       btn]
      btn)))

(defn group
  "Buttons joined into one rounded box; its children get :in-group? true.
  Original: e1."
  [& children]
  (let [[props children] (if (map? (first children)) [(first children) (rest children)] [nil children])]
    (into [:div {:class "us-f24a24a4 us-d63968f5 us-571392bc us-14d2eb58 us-7c5ecf85 us-e1f68ad3 us-095ad1d2"
                 :style (:style props)}]
          (map (fn [c] (if (and (vector? c) (map? (second c))) (update c 1 #(merge {:in-group? true} %)) c)))
          children)))

(defn subopts-toggle
  "The narrow ⋮ button that opens a group's extra options. Original: wtd."
  [{:keys [on-click tooltip disabled?]}]
  (let [btn [:button {:class (cx "us-f24a24a4 us-095ad1d2 us-18c54492 us-51a8d203 us-7c5ecf85"
                                 (when-not disabled? "us-089367ae")
                                 (if disabled? "us-1c9a3d0c" "us-31dca1a2")
                                 "us-964186a3 us-31c70bdf us-ca36272f"
                                 (when-not disabled? "us-e2e9a420"))
                      :on-mouse-down prevent-default
                      :on-context-menu (when-not disabled? on-click)
                      :on-click (when-not disabled? on-click)}
             [icon {:icon :ellipsis-1-vert-20 :class "us-bf33847e"}]]]
    (if disabled? btn [common.tooltip/tooltip {:tooltip tooltip :alignment :top :distance 15} btn])))

(defn divider
  "Original: OQ."
  []
  [:div {:class "us-f24a24a4 us-dfd90de8 us-aba34e99 us-e1f68ad3 us-5ae4aaf0"}])

(defn wide-divider
  "Original: PQ."
  []
  [:div {:class "us-f24a24a4 us-70afa341 us-aba34e99 us-e1f68ad3 us-5ae4aaf0"}])

(defn arrow
  "A popover's pointer: :top, :bottom, :left or :right, or [side offset].
  Original: tsd."
  [{:keys [pos color size style] :or {size 11}}]
  (let [side (if (vector? pos) (first pos) pos)
        offset (when (vector? pos) (second pos))]
    [:div {:aria-hidden true :class "us-29a0b051"
           :style (merge {:height size :width size}
                         (case side :top {:top 0} :left {:left 0} :bottom {:bottom (- size)} :right {:right (- size)})
                         (cond (#{:left :right} pos) {:top "50%"}
                               (#{:top :bottom} pos) {:left "50%"}
                               (#{:left :right} side) (if (pos? offset) {:top (+ offset size)} {:bottom (- offset)})
                               :else (if (pos? offset) {:left (+ offset size)} {:right (- offset)}))
                         style)}
     [:div {:class "us-921d9c17 us-82dece87"
            :style {:background color :height size :width size
                    :transform (str "translate(-50%, -50%) rotate(45deg) rotate("
                                    (case side :top 180 :left 90 :bottom 0 :right -90) "deg)")}}]]))

(defn popover
  "A small elevated menu box. Original: $W.AQ (size :small)."
  [{:keys [visible? arrow-pos class style id ref on-click size] :or {visible? true}} & children]
  (into [:div {:id id
               :ref ref
               :on-click on-click
               :class (cx "us-b714648c" (if (= :medium size) "us-cb9d2777 us-795f0aa8" "us-3a729614 us-ff34a5d8")
                          class "us-c54f19f1" (when-not visible? "us-6f043981"))
               :style (merge {"--shortcut-bg-color" "var(--us-bg-shortcut-elevated-d8f0b109)"
                              "--shortcut-color" "var(--us-fg-base-elevated-88b39708)"}
                             style)}]
        (concat children
                (when arrow-pos [[arrow {:pos arrow-pos :color "var(--us-bg-menu-elevated-78ed26b8)"}]]))))

(defn- menu* [{:keys [center-on-overflow? visible? bottom-placement? id] :or {visible? true}} items]
  (let [[height set-height] (react/use-state 0)
        ;; One ref function: a new one each render (the bar moves as the board zooms)
        ;; would have the popover render again for nothing.
        measure! (react/use-memo (fn [] (fn [el] (when el (let [h (.-scrollHeight el)] (set-height (fn [old] (if (= old h) old h)))))))
                                 #js [])
        pos (:context-bar-pos (react/use-context context))
        below? (if (some? bottom-placement?) bottom-placement? (< (:y pos) (+ height 30)))]
    [popover {:id id :visible? visible? :arrow-pos (if below? :top :bottom)
               :class (cx "us-faac27e1" (if (zero? height) "us-ef238612" "us-31dca1a2") "us-8d68781e"
                          (if center-on-overflow? "us-c9dc9209 us-49f0d08a" "us-63afd5f5 us-e8150d53")
                          (if below? "us-bc7feefa" "us-edfd5303"))}
      (into [:div {:class "us-095ad1d2 us-4c8942f4 us-5610b407"
                   :ref measure!}]
            items)]))

(defn bar-pos
  "The bar's screen position, inside the bar. Original: (Ep $0)."
  []
  (:context-bar-pos (react/use-context context)))

(defn menu
  "A popover above (or below) the bar holding a column of items. Original: M5."
  [props & items]
  [:f> menu* props items])

(defn- item-title
  "Original: hff."
  [title selected?]
  (when title
    [:div {:class (cx "us-687a0a88 us-9ec04db2 us-4f533e12 us-3cab86ec" (if selected? "us-79b3c251" "us-bf33847e") "us-a29ad855")}
     title]))

(defn menu-item
  "Original: i3."
  [{:keys [selected? icon title shortcut on-click style class prevent-blur?] :or {prevent-blur? true}}]
  [:div {:class (cx "us-529b313e us-79e5b02a us-1d86bf08 us-089367ae us-095ad1d2 us-18c54492 us-571392bc us-55dfc0f6"
                    (if selected? "us-e414f632 us-661be846" "us-e2e9a420 us-661be846")
                    (when selected? "us-16bd70d4 us-661be846 us-f16c84bd")
                    class)
         :style (merge (when selected?
                         {"--contextbar-menu-item-selected-bg" (theme-var :selected)
                          "--contextbar-menu-item-selected-hover-bg" (theme-var :selected-hover)})
                       style)
         :on-click on-click
         :on-mouse-down (when prevent-blur? prevent-default)}
   (when icon
     [symbol-icon {:icon icon :icon-style {:color (if selected? "var(--us-fg-on-color-31249f46)" "var(--us-fg-base-elevated-88b39708)")}}])
   [item-title title selected?]
   (when shortcut [keys-label shortcut :class "us-90f0ed37"])])

(defn- checkbox
  "Original: kff."
  [checked?]
  [:div {:aria-hidden true
         :class (cx "us-4bff2973 us-f4c2f71f us-e647e1db us-f24a24a4 us-65cc9983 us-14d2eb58"
                    (if checked? "us-3900c091" "us-75801d75") (when-not checked? "us-2cbcdad8"))
         :style (when checked? {"--contextbar-checkbox-checked-bg" (theme-var :selected)})}
   (when checked? [icon {:icon :checkmark-12 :class "us-29a0b051 us-07510f9e us-88bae84e us-79b3c251" :width 12 :height 12}])])

(defn check-item
  "A menu item with a checkbox. Original: lKg."
  [{:keys [icon title on-click selected? shortcut style]}]
  [:div {:class "us-529b313e us-79e5b02a us-089367ae us-095ad1d2 us-18c54492 us-571392bc us-55dfc0f6 us-e2e9a420 us-661be846"
         :style style :on-click on-click :on-mouse-down prevent-default}
   [checkbox selected?]
   [symbol-icon {:icon icon :icon-style {:color "var(--us-fg-base-elevated-88b39708)"}}]
   [item-title title false]
   (when shortcut [keys-label shortcut :class "us-90f0ed37"])])

(defn grid-item
  "A swatch-sized cell in a grid menu. Original: kgf."
  [{:keys [selected? on-click on-mouse-down size style] :or {size 28} :as props} & children]
  (into [:div (merge (dissoc props :selected? :size :style :on-click)
                     {:class (cx "us-095ad1d2 us-18c54492 us-53606eab"
                                 (if selected? "us-571392bc us-661be846" "us-92cab5c4 us-1e813d71 us-c71d4952 us-661be846")
                                 (when (or on-click on-mouse-down) "us-089367ae") "us-46d770c6")
                      :style (merge {:width size :height size
                                     "--contextbar-grid-item-hover-bg" "var(--us-bg-swatch-hover-7ebb8533)"
                                     :background-color (if selected? (theme-var :selected) :transparent)}
                                    style)
                      :on-click on-click})]
        children))
