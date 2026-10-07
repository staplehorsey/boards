(ns app.report.views
  "The report modals: Report a problem (the chooser), Report an issue (a
  bug, with its upload progress), Report content (abuse) and its thank-you.
  Original: nEg with mEg (the chooser), lEg with iEg, dEg and fEg (the bug
  report), ICg with FCg and MCg with JCg (the abuse report and its
  thank-you), main.js:305149-306318; the prompt they sit in is $W.v5 (aY,
  YAj and the close button FT)."
  (:require [app.report.abuse.state]
            [app.report.bug.state]
            [app.report.state]
            [app.root.state]
            [app.root.views :as root-views]
            [common.button :refer [styled-button centered button-icon]]
            [common.dialog :as dialog]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- close-button
  "Original: FT."
  [{:keys [on-click]}]
  [styled-button {:aria {:label "Close"} :on-click on-click :size :tiny :variant :borderless
                  :class (cx (css :height "32px" :padding 0 :position :absolute :right "8px" :top "8px" :width "32px" :z-index 1)
                             (css :color (v :fg-subtler))
                             [(css "&:not(:disabled):hover" {:color (v :fg-base)})])}
   [button-icon :close-16]])

(defn- prompt
  "A modal card with a close button. Original: $W.v5 (aY with YAj)."
  [{:keys [on-close labelledby prompt-class]} & children]
  [dialog/dialog {:on-close on-close :aria-labelledby labelledby
                  :class (css :align-items :flex-start :padding-top "max(12vh,40px)")}
   (into [:div {:class (cx (css :background-color (v :bg-modal) :border-radius "6px" :flex-grow 1 :flex-shrink 0
                                :flex-basis "0%" :margin "16px" :max-width "600px" :padding-block "80px"
                                :padding-inline 0 :position :relative)
                           prompt-class)}
          [close-button {:on-click on-close}]]
         children)])

(defn- title
  "Original: nAh."
  [{:keys [id class]} text]
  [:h1 {:id id
        :class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "24px" :font-weight 700 :line-height 1.2
                        :margin-top 0 :color (v :fg-base))
                   (css :margin-bottom "8px") class)}
   text])

(defn- subtitle
  "Original: qAh."
  [{:keys [class]} text]
  [:div {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1.4)
                    (css :color (v :fg-subtle) :text-align :center :margin-bottom "32px") class)}
   text])

(defn- textarea
  "A growing text area. Original: $W.cfe (bfe with :tag :textarea)."
  [{:keys [value placeholder on-change on-escape read-only? min-height class]}]
  [:textarea {:value (or value "") :placeholder placeholder :auto-focus true :read-only read-only?
              :on-change #(on-change (.. % -target -value))
              :on-key-down #(when (= "Escape" (.-key %)) (.stopPropagation %) (on-escape))
              :style {:min-height (str min-height "px")}
              :class (cx (css :width "100%" :box-sizing :border-box :resize :vertical :padding "10px" :border-radius "6px"
                              :border-width "1px" :border-style :solid :border-color (v :border-base)
                              :background-color (v :bg-base) :color (v :fg-base) :outline-style :none
                              :font-family "Dinsical,system-ui,sans-serif" :font-size "16px")
                         class)}])

(defn- cancel-button
  "Original: $W.vX."
  [{:keys [on-click disabled?]}]
  [styled-button {:size :m :variant :secondary :on-click on-click :disabled? disabled?} [centered "Cancel"]])

(defn- submit-button
  "Original: $W.uW."
  [{:keys [value disabled?]}]
  [styled-button {:size :m :variant :primary :tint :green :type :submit :disabled? disabled?} [centered value]])

(defn- form
  "Original: $W.wX."
  [{:keys [on-submit]} & children]
  (into [:form {:on-submit (fn [^js e] (.preventDefault e) (on-submit))}] children))

;; ---------------------------------------------------------------------------
;; Report a problem

(defn- choice
  "Original: mEg."
  [{:keys [title description on-click class]}]
  [:div {:on-click on-click :role :button :tab-index 0
         :class (cx (css :display :flex :justify-content :space-between :gap "16px" :padding-block "12px"
                         :padding-right "17px" :padding-left "12px" :border-color (v :border-base) :border-width "1px"
                         :border-style :solid :border-radius "6px" :background-color (v :bg-panel) :cursor :pointer)
                    class)}
   [:div {:class (css :display :flex :flex-direction :column)}
    [:div {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "18px" :font-weight 400 :line-height 1
                       :margin-bottom "10px" :color (v :fg-base))}
     title]
    [:div {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4
                       :max-width "368px" :color (v :fg-subtle))}
     description]]
   [:div {:class (css :display :flex :align-items :center)}
    [styled-button {:variant :primary :tint :green} [centered "Start"]]]])

(defn- report-modal
  "Original: nEg."
  []
  [prompt {:labelledby "report-a-problem" :prompt-class (css :padding "32px")
           :on-close #(flow/dispatch :app.report.state/close-report-modal)}
   [:header [title {:id "report-a-problem" :class (css :text-align :center :margin-bottom "24px")} "Report a problem"]]
   [choice {:title "Report an Issue" :description "There is an unexpected problem with the product."
            :on-click #(flow/dispatch :app.report.bug.state/show-report-bug-modal)
            :class (css :margin-bottom "24px")}]
   [choice {:title "Report content"
            :description "The content shown here is inappropriate, fraudulent or has suspicious activity."
            :on-click #(flow/dispatch :app.report.abuse.state/show-report-modal
                                      {:on-cancel (fn [] (flow/dispatch :app.report.state/show-report-modal))})}]])

(defmethod root-views/modal-view* :app.report.state/report [_ & _] [report-modal])

;; ---------------------------------------------------------------------------
;; Report an issue

(defn- progress-bar
  "The upload's progress, then thanks; closes itself 2s after it's done.
  Original: fEg."
  [progress]
  (let [done? (>= progress 1)]
    (r/with-let [_ (when done?
                     (js/setTimeout (fn []
                                      (flow/dispatch :app.report.bug.state/close)
                                      (flow/dispatch :app.report.bug.state/set-description nil))
                                    2000))]
      [:div {:data-wc "bug-report-progress"
             :class (css :height "50px" :background-color (v :bg-inset) :border-radius "6px" :position :relative)}
       [:div {:class (css :background-color (v :bg-theme-green-base) :border-bottom-left-radius "6px"
                          :border-top-left-radius "6px" :margin-top "45px" :height "5px" :position :relative
                          :transition "width .2s")
              :style {:width (str (* progress 100) "%")}}]
       [:div {:class (css :position :absolute :top 0 :left 0 :width "100%" :color (v :fg-base) :font-weight 500
                          :display :flex :justify-content :center :align-items :center :height "45px")}
        (if done? "✔ Thanks!" "Submitting")]])))

(defn- bug-form
  "Original: iEg with dEg (the description)."
  []
  (let [progress (<sub :app.report.bug.state/progress)
        error (<sub :app.report.bug.state/error)
        text-class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 400 :line-height 1.4
                        :color (v :fg-base))]
    [form {:on-submit #(flow/dispatch :app.report.bug.state/submit)}
     [textarea {:value (<sub :app.report.bug.state/description) :placeholder "Please describe the issue..."
                :read-only? (some? progress) :min-height 100
                :class (css :line-height "20px" :margin-top "20px" :margin-bottom "12px")
                :on-change #(flow/dispatch :app.report.bug.state/set-description %)
                :on-escape #(flow/dispatch :app.report.bug.state/close)}]
     [:div {:class (cx text-class (css :margin-bottom "12px" :display :flex :text-wrap :pretty))}
      [:div "Your report will include:"
       [:ul {:class (css :margin-top "4px" :padding-left "20px")}
        [:li "A snapshot of the current screen you are in"]
        [:li "Your browser and device information"]]]]
     [:label {:class (cx text-class (css :margin-bottom "20px" :display :flex :align-items :flex-start :text-wrap :pretty))}
      [:input {:type :checkbox :checked (boolean (<sub :app.report.bug.state/allow-support-access?))
               :class (css :margin-top 0 :margin-right "8px")
               :on-change #(flow/dispatch :app.report.bug.state/set-allow-support-access (.. % -target -checked))}]
      [:div "Allow support to access your account for troubleshooting (optional)."]]
     (if progress
       ^{:key (>= progress 1)} [progress-bar progress]
       [:<>
        (when error
          [:div {:role :alert
                 :class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1
                             :color (v :fg-accent-danger) :margin-bottom "10px")}
           error])
        [:div {:class (css :display :grid :grid-template-columns "1fr 1fr" :gap "10px" :justify-content :flex-end)}
         [cancel-button {:on-click #(flow/dispatch :app.report.bug.state/close)}]
         [submit-button {:value "Submit"}]]])]))

(defn- report-bug-modal
  "Original: lEg."
  []
  [prompt {:labelledby "report-bug-header" :prompt-class (css :padding "32px")
           :on-close #(flow/dispatch :app.report.bug.state/close)}
   [:h2 {:id "report-bug-header"
         :class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "24px" :font-weight 700 :line-height 1.2
                     :color (v :fg-base) :text-align :center :margin 0)}
    "Report an issue"]
   [bug-form]])

(defmethod root-views/modal-view* :app.report.bug.state/report-bug [_ & _] [report-bug-modal])

;; ---------------------------------------------------------------------------
;; Report content (abuse)

(defn- abuse-modal
  "Original: ICg with FCg (the description)."
  [{:keys [on-cancel]}]
  (let [close #(flow/dispatch :app.report.abuse.state/close-report-modal)
        submitting? (<sub :app.report.abuse.state/submitting?)
        error (<sub :app.report.abuse.state/error)]
    [prompt {:labelledby "report-content" :prompt-class (css :padding "32px") :on-close close}
     [form {:on-submit #(flow/dispatch :app.report.abuse.state/submit)}
      [:header
       [title {:id "report-content" :class (css :text-align :center)} "Report content"]
       [subtitle {:class (css :margin-bottom 0)}
        "Briefly describe the issue (e.g. inappropriate, fraudulent or suspicious activity)."]]
      [textarea {:value (<sub :app.report.abuse.state/description) :placeholder "I would like to report this because..."
                 :read-only? submitting? :min-height 140
                 :class (css :line-height "20px" :margin-block "20px")
                 :on-change #(flow/dispatch :app.report.abuse.state/set-description %)
                 :on-escape close}]
      (when error
        [:div {:role :alert :class (css :color (v :fg-accent-danger) :margin-bottom "10px" :font-weight 500)} error])
      [:div {:class (css :display :grid :grid-template-columns "1fr 1fr" :gap "10px")}
       [cancel-button {:on-click (or on-cancel close)}]
       [submit-button {:value "Send" :disabled? submitting?}]]]]))

(defmethod root-views/modal-view* :app.report.abuse.state/report-modal [_ args] [abuse-modal args])

(defn- success-modal
  "Original: MCg with JCg (the picture)."
  []
  (let [close #(flow/dispatch :app.root.state/close-modal)]
    [prompt {:labelledby "abuse-report-success" :prompt-class (css :padding 0) :on-close close}
     [:div {:class (css :height "170px" :width "100%" :background-color (v :bg-inset) :position :relative
                        :border-top-left-radius "6px" :border-top-right-radius "6px")}
      [:img {:class (css :position :absolute :bottom "-1px" :left "227px")
             :src "/s/images/document-with-checkmark_8e5092fe91864eebc0c0aeb8d49e1722.svg"}]]
     [:div {:class (css :padding-inline "32px" :padding-bottom "32px")}
      [:header [title {:id "abuse-report-success" :class (css :margin-top "32px" :margin-bottom "8px" :text-align :center)}
                "Thanks for the heads up!"]]
      [:div {:class (css :display :flex :flex-direction :column :margin 0 :margin-bottom "24px" :align-items :center)}
       [:div {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 400 :line-height 1.4
                          :text-align :center :margin-bottom "16px" :color (v :fg-subtle) :max-width "432px")}
        "Your feedback has been passed along to our team for review. Thanks for making Boards better!"]
       [:a {:href "/" :on-click (fn [^js e] (.preventDefault e) (close))
            :class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                        :color (v :fg-accent-blue) :text-decoration-line :underline :text-decoration-thickness "2px"
                        :text-underline-offset "3px")}
        "Go back to your workspace"]]
      [styled-button {:variant :primary :tint :green :size :l :class (css :width "100%") :on-click close}
       [centered "Done"]]]]))

(defmethod root-views/modal-view* :app.report.abuse.state/success-modal [_ & _] [success-modal])
