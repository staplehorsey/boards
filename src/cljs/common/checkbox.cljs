(ns common.checkbox
  "The original's checkbox: a 16px box that fills with its tint and shows a
  check when checked, keyboard-reachable (role checkbox), with a hidden native
  input for forms and an optional label beside it. Original: $W.Efe (the
  labelled checkbox) over Hee (the tint) and yee/tee/nee (the box, its
  drawing and the check mark), main.js:233637-233760, 456695-456770."
  (:require [common.elevated :as elevated]
            [red.react :as react]
            [uni.core :refer [css cx]]))

(def ^:private tint-classes
  "By [tint elevated? disabled?]: the box's colors as --fancy-checkbox-*
  variables. Original: Aee."
  (zipmap [[:blue :elevated] [:green] [:green :elevated :disabled] [:pink :elevated :disabled] [:purple]
           [:purple :elevated] [:green :elevated] [:red] [:pink :elevated] [:blue] [:blue :elevated :disabled]
           [:red :elevated] [:green :disabled] [:blue :disabled] [:purple :disabled] [:purple :elevated :disabled]
           [:pink :disabled] [:pink] [:red :disabled] [:red :elevated :disabled]]
          (clojure.string/split "us-b09e6bfc us-f689c657 us-064fad41 us-39207bc3 us-ad4e56c0 us-e3079230 us-a75e6132 us-164a0bf9 us-04a2a143 us-782cc136 us-9b0b181c us-8e85b411 us-5341de14 us-02500167 us-6a65819d us-96000124 us-5f8f38b0 us-e3ff51e5 us-36d8d5b1 us-45b6b015" #" ")))

(def ^:private size 16)
(def ^:private border-width 2)
(def ^:private radius 2)

(defn- check-mark
  "Original: nee."
  []
  [:svg {:height size :width size :view-box "0 0 18 18"}
   [:path {:fill "var(--fancy-checkbox-icon-color)"
           :d "M7.05246 12.703L4.71542 10.6327C4.32275 10.2848 4.26832 9.69092 4.59149 9.27785C4.94407 8.82589 5.60426 8.76563 6.03313 9.14566L7.64267 10.5715L11.8624 5.36868C12.2043 4.94686 12.8205 4.87688 13.2479 5.21123C13.6867 5.55432 13.7589 6.18998 13.4082 6.62249L8.53443 12.632C8.19279 13.0529 7.57658 13.1229 7.14892 12.7895C7.11442 12.7623 7.08235 12.7331 7.05246 12.703Z"}]])

(defn- drawing
  "The box's outline, its fill and the check. Original: tee."
  [checked?]
  (let [half (/ border-width 2)]
    [:svg {:aria-hidden true :class (css :position :absolute :top 0 :left 0 :pointer-events :none)
           :height size :width size :view-box (str "0 0 " size " " size)}
     [:rect {:x half :y half :width (- size border-width) :height (- size border-width) :fill :none
             :rx (- radius half) :ry (- radius half)
             :style {:stroke (if checked? "var(--fancy-checkbox-active-color)" "var(--fancy-checkbox-border-color)")
                     :transition (if checked? "0.3s stroke" "0.15s stroke") :stroke-width border-width}}]
     [:rect {:x 0 :y 0 :width size :height size :rx radius :ry radius
             :class (cx (css :transform-origin "50%") (when-not checked? (css :opacity 0 :transform "scale(.1)")))
             :style {:fill (if checked? "var(--fancy-checkbox-active-color)" "var(--fancy-checkbox-border-color)")
                     :transition (when checked? "0.15s opacity, 0.3s transform, fill 0.15s")}}]
     [:g {:class (cx (css :transform-origin "50%")
                     (if checked? (css :transition "opacity .15s,transform .3s") (css :opacity 0 :transform "scale(.1)")))}
      [check-mark]]]))

(defn- checkbox*
  [{:keys [checked? disabled? label on-change tint id class style data-wc]} children]
  (let [elevated? (elevated/elevated?)
        tint (if (#{:blue :green :pink :purple :red} tint) tint :green)
        tint-class (get tint-classes (cond-> [tint] elevated? (conj :elevated) disabled? (conj :disabled)))
        [label-id] (react/use-state (str (gensym "checkbox-label")))
        toggle (fn [^js e]
                 (.stopPropagation e)
                 (when (and on-change (not disabled?)) (on-change (not checked?))))]
    (into [:span {:class (cx (css :align-items :center) (when-not disabled? (css :cursor :pointer))
                             (css :display :inline-flex :position :relative) class)
                  :style style
                  :on-click (when (and (seq children) (not disabled?)) toggle)}
           [:input {:aria-hidden true :checked (boolean checked?) :disabled disabled? :id id :tab-index -1 :type :checkbox
                    :on-change (fn [^js e] (toggle e))
                    :class (css :height "1px" :left 0 :margin 0 :opacity 0 :position :absolute :top 0 :width "1px")}]
           ;; Original: Hee over yee.
           [:span {:class (cx (css :display :block :position :relative :user-select :none
                                   :background-color "var(--fancy-checkbox-box-background-color)")
                              "fancy-checkbox-box" tint-class)
                   :style {"--fancy-checkbox-box-background-color" "var(--fancy-checkbox-background-color)"
                           :border-radius radius :height size :width size}}
            [:div {:role :checkbox :tab-index (if disabled? -1 0) :aria-checked (boolean checked?) :aria-disabled disabled?
                   :aria-label label :aria-labelledby (when (and (not label) (seq children)) label-id) :data-wc data-wc
                   :style {:border-width border-width :height size :width size}
                   :class (cx (css :position :absolute :top 0 :left 0 :z-index 1 :border-style :solid :border-color "#0000"
                                   :border-radius :inherit "us-f3397aed")
                              [(css "&:focus-visible:not([disabled])" {:outline-color (v :border-focus) :outline-width "2px" :outline-style :solid})
                               (css "&:focus-visible:not([disabled])" {:outline-offset "1px"})]
                              (when-not disabled? (css :cursor :pointer)))
                   :on-mouse-down #(.preventDefault %)
                   :on-click toggle
                   :on-key-down (fn [^js e] (when (#{" " "Enter"} (.-key e)) (.preventDefault e) (toggle e)))}]
            [drawing checked?]]]
          (when (seq children)
            [(into [:span {:id label-id :class (css :display :flex :margin-left "6px")}] children)]))))

(defn checkbox
  "[checkbox {:checked? :disabled? :on-change (fn [checked?]) :label (its
  accessible name, without visible words) :tint (:green by default) :id
  :class :style :data-wc} & words]. Original: $W.Efe."
  [props & children]
  [:f> checkbox* props children])
