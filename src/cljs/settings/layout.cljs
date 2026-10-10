(ns settings.layout
  "The pieces the original's settings pages are made of: a section (n8)
  with its heading ($W.o8) over a card ($W.p8) of rows (S4), each a label
  (k8) and a value (l8, with an action button, g7i) of text (m8); the danger
  zone's rows (y1i); the form fields ($W.sX labels, $W.jW inputs, the
  $W.uX button row); and the modal card the settings' dialogs sit in
  ($W.v5 / bSe: aY with YAj and the close button FT).
  Original: main.js:456931-457260, 486687, 370882."
  (:require [common.button :refer [styled-button centered button-icon]]
            [common.dialog :as dialog]
            [common.fancy-input :refer [fancy-input]]
            [uni.core :refer [css cx]]))

(defn section
  "Original: n8."
  [& children]
  (into [:div {:class (css :margin-bottom "16px")}] children))

(defn heading
  "Original: $W.o8 (bWm)."
  [{:keys [class style]} & children]
  (into [:h2 {:class (cx "us-b11a0c3a us-68b53c54 us-d429dd86" class) :style style}] children))

(defn card
  "Original: $W.p8 (Nqn)."
  [{:keys [class] :as props} & children]
  (into [:div (assoc props :class (cx "us-98a4f358 us-17979cfb us-70ba5c6d us-193fa91d us-3423d080 us-571392bc us-3162ed18 us-4286499f us-211be567" class))]
        children))

(defn row
  "Original: S4."
  [{:keys [class style] :as props} & children]
  (into [:div (assoc (dissoc props :class :style)
                     :class (cx (css :padding "16px" :display :flex :align-items :flex-start
                                     :border-bottom-color (v :border-subtle) :border-bottom-width "1px" :border-bottom-style :solid)
                                [(css "&:last-child" {:border-style :none})]
                                class)
                     :style style)]
        children))

(defn label
  "Original: k8 (cWm)."
  [{:keys [class style]} & children]
  (into [:div {:class (cx "us-86e79ae0 us-0a117702 us-f24a24a4 us-68b53c54 us-44fcb551 us-f1978c5d us-095ad1d2 us-18c54492" class)
               :style style}]
        children))

(defn text
  "Original: m8 (dWm)."
  [{:keys [class style id]} & children]
  (into [:div {:id id :class (cx "us-65b66b62 us-687a0a88 us-68b53c54" class) :style style}] children))

(defn action-button
  "A small secondary button. Original: g7i."
  [props & children]
  (into [styled-button (merge {:variant :secondary :size :xs} props)] children))

(defn value
  "The value of a row, with an optional action button at its end.
  Original: l8."
  [{:keys [action action-wc class style on-action]} & children]
  (cond-> (into [:div {:class (cx (css :flex-grow 1 :display :flex :align-items :center) class) :style style}] children)
    action (conj [action-button {:data-wc action-wc :on-click on-action :class (css :justify-self :end)} [centered action]])))

(defn danger-row
  "A row of the danger zone: a label, what it is about and a red action.
  Original: y1i."
  [{:keys [label action on-action disabled?]} & children]
  [row {:class (css :align-items :center)}
   [settings.layout/label {:class (css :flex-shrink 0)} label]
   (into [:div {:class (cx (css :flex-grow 1 :display :flex :align-items :center) (css :min-width 0 :overflow :hidden))}] children)
   [styled-button {:variant :secondary :tint :red :size :xs :class (css :margin-left "8px") :disabled? disabled? :on-click on-action}
    [centered action]]])

;; ---------------------------------------------------------------------------
;; Forms

(defn field-label
  "Original: $W.sX."
  [{:keys [for]} & children]
  (into [:label {:html-for for :class (css :display :block :margin-bottom "6px" :font-weight 500 :color (v :fg-base))}] children))

(defn input
  "Original: $W.jW (a fancy input bound to a value)."
  [{:keys [value on-change class] :as props}]
  [fancy-input (merge (dissoc props :value :on-change)
                      {:value (or value "") :size (or (:size props) :m) :container-class class
                       :on-change #(on-change (.. % -target -value))})])

(defn buttons
  "Original: $W.uX."
  [{:keys [class]} & children]
  (into [:div {:class (cx (css :display :flex) class)}] children))

(defn submit-button
  "Original: $W.uW."
  [{:keys [value disabled? class size on-click]}]
  [styled-button {:type :submit :variant :primary :tint :green :size (or size :s) :disabled? disabled? :class class
                  :on-click on-click}
   [centered value]])

(defn cancel-button
  "Original: $W.vX."
  [{:keys [value disabled? class size on-click]}]
  [styled-button {:variant :secondary :size (or size :s) :disabled? disabled? :class class :on-click on-click}
   [centered (or value "Cancel")]])

(defn form-error [error]
  (when error
    [:div {:role :alert :class (css :color (v :fg-accent-danger) :margin-bottom "12px" :font-weight 500)} error]))

(defn form
  "Original: $W.wX."
  [{:keys [on-submit class]} & children]
  (into [:form {:class class :on-submit (fn [^js e] (.preventDefault e) (when on-submit (on-submit)))}] children))

;; ---------------------------------------------------------------------------
;; Dialogs

(defn- close-button
  "Original: FT."
  [{:keys [on-click]}]
  [styled-button {:aria {:label "Close"} :on-click on-click :size :tiny :variant :borderless
                  :class (cx (css :height "32px" :padding 0 :position :absolute :right "8px" :top "8px" :width "32px" :z-index 1)
                             (css :color (v :fg-subtler))
                             [(css "&:not(:disabled):hover" {:color (v :fg-base)})])}
   [button-icon :close-16]])

(defn prompt
  "A modal card with a close button. Original: $W.v5 / bSe (aY with YAj);
  :centered? is bSe's own placement, :scrim-class its :container-class."
  [{:keys [on-close labelledby class data-wc centered? scrim-class]} & children]
  [dialog/dialog {:on-close on-close :aria-labelledby labelledby
                  :class (cx (if centered?
                               ;; bSe as it is: 60px above and below, the card in the middle.
                               (css :padding-block "60px")
                               (css :align-items :flex-start :padding-top "max(12vh,40px)"))
                             scrim-class)}
   (into [:div {:data-wc data-wc
                :class (cx (if centered?
                             (cx (css :background-color (v :bg-modal) :border-radius "6px" :margin :auto :position :relative)
                                 (css :box-shadow "0 10px 30px #0000004d"))
                             (css :background-color (v :bg-modal) :border-radius "6px" :flex-grow 1 :flex-shrink 0
                                  :flex-basis "0%" :margin "16px" :max-width "600px" :position :relative))
                           class)}
          [close-button {:on-click on-close}]]
         children)])

(defn dialog-header
  "A dialog's centered title and description. Original: XHe."
  [{:keys [header-id title desc]}]
  [:div {:class (css :display :flex :flex-direction :column :gap "8px" :align-items :center :text-align :center)}
   [:h1 {:id header-id :class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "24px" :font-weight 700
                                   :line-height 1.2 :color (v :fg-base) :margin 0)}
    title]
   (when desc
     [:span {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1.4
                         :color (v :fg-subtle))}
      desc])])
