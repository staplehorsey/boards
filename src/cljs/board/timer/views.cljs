(ns board.timer.views
  "The timer's panels. Original: board.timer.views (main.js:337575-338058,
  501089-501190, with the tool's setup panel xRh).
  While the Timer tool is active its setup panel (presets, or the time typed
  in) sits to the right of the toolbar; once started, the timer shows over
  the board's top right, full or folded to a pill (collapsed)."
  (:require [board.state.access]
            [board.tool.state]
            [board.timer.state :as state]
            [board.toolbar.views :as toolbar-views]
            [board.viewport.state]
            [board.voting.state]
            [common.button :as button]
            [common.elevated :refer [elevated]]
            [common.icon :as icon]
            [clojure.string :as str]
            [common.tooltip :refer [tooltip]]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private digits (css :font-weight 700 :display :flex))

(defn- pad2 "Two digits. Original: IQh." [n] (if (< -1 n 10) (str "0" n) (str n)))

(defn- panel
  "The timer's card. Original: qRh."
  [{:keys [class style]} & children]
  [elevated {}
   (into [:div {:class (cx (css :width "278px" :background-color (v :bg-menu-elevated) :border-radius "3px"
                                :box-shadow (v :shadow-subtler-elevated) :user-select :none)
                           class)
                :style style}]
         children)])

(defn- bar
  "A row of the card. Original: EQh."
  [& children]
  (into [:div {:class (css :display :flex :align-items :center :height "45px" :padding-inline "14px" :width "100%"
                           :border-bottom-color (v :border-subtle-elevated) :border-bottom-width "1px"
                           :border-bottom-style :solid)}]
        children))

(defn- row
  "Original: lRh."
  [& children]
  (into [:div {:class (css :display :flex :align-items :center :justify-content :space-between :flex-wrap :wrap
                           :padding-block "11px" :padding-inline "16px")}]
        children))

(defn- icon-button
  "Original: xQh."
  [{:keys [label] :as props} icon-name]
  [button/styled-button (merge {:variant :borderless :size :tiny :class (css :padding "6px") :aria {:label label}}
                               (dissoc props :label))
   [button/button-icon icon-name]])

(defn- paused-badge
  "Original: wQh."
  [{:keys [compact?]}]
  [:div {:class (cx (css :text-transform :uppercase :letter-spacing ".88px" :font-family "Dinsical,system-ui,sans-serif"
                         :font-size "11px" :font-weight 700 :line-height 1 "us-02685b97")
                    (css :background-color (v :bg-strong-elevated) :color (v :fg-base-elevated) :padding-top "4px"
                         :padding-right "4px" :padding-bottom "3px" :padding-left "5px" :border-radius "2px")
                    (if compact? (css :margin-left "9px") (css :margin-left "7px")))}
   "Paused"])

(defn- mute-button
  "Original: AQh."
  [muted?]
  [tooltip {:tooltip (if muted? "Unmute" "Mute") :alignment :top :distance 10}
   (if muted?
     [icon-button {:on-click #(flow/dispatch ::state/unmute) :label "Unmute"} :sound-off-20]
     [icon-button {:on-click #(flow/dispatch ::state/mute) :label "Mute"} :sound-on-20])])

(defn- header
  "The card's title bar. Original: HQh."
  [{:keys [show-back? on-back paused? show-close? on-close show-collapse? show-mute-btn?]}]
  [bar
   (if show-back?
     [tooltip {:tooltip "Edit time" :alignment :top :distance 10}
      [icon-button {:on-click on-back :label "Edit time"} :chevron-left-20]]
     [icon/icon {:icon :timer-20 :color "var(--us-fg-base-elevated-88b39708)"}])
   [:span {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "18px" :font-weight 500
                           :line-height 1 "us-ed67820c")
                      (css :margin-left "6px" :color (v :fg-base-elevated)))}
    "Timer"]
   (when paused? [paused-badge {}])
   [:div {:class (css :display :flex :align-items :center :margin-left :auto)}
    (when show-mute-btn? [mute-button (<sub ::state/muted?)])
    (when (and show-mute-btn? (or show-collapse? show-close?))
      [:div {:class (css :height "22px" :width "1px" :background-color (v :border-subtle-elevated)
                         :margin-left "10px" :margin-right "8px")}])
    (when show-collapse?
      [tooltip {:tooltip "Collapse" :alignment :top :distance 10}
       [icon-button {:on-click #(flow/dispatch ::state/set-collapsed true) :label "Collapse"} :collapse-20]])
    (when show-close?
      [tooltip {:tooltip "Close" :alignment :top :distance 10}
       [icon-button {:on-click on-close :label "Close"} :close-20]])]])

(defn- clock
  "mm:ss. Original: LQh."
  [{:keys [compact? class style colon-style seconds]}]
  [:div {:class (cx digits
                    (if compact?
                      (css :font-size "18px" :line-height "28px" "us-8406dc84 us-d55419c6")
                      (css :font-size "54px" :line-height "64.8px"))
                    (css :color (v :fg-base-elevated))
                    class)
         :style style}
   (pad2 (quot seconds 60))
   [:div {:class (if compact? (css :line-height "25px") (css :line-height "55px")) :style colon-style} ":"]
   (pad2 (mod seconds 60))])

;; ---------------------------------------------------------------------------
;; Typing the time in

(defn- time-input
  "A two digit field. Original: SQh."
  [{:keys [value on-change on-start on-filled on-left-exit on-right-exit max-value auto-focus class input-ref]}]
  (r/with-let [text (r/atom value)]
    [:input
     {:max-length 2
      :ref input-ref
      :auto-focus auto-focus
      :on-focus #(.select (.-currentTarget %))
      :value @text
      :on-blur (fn []
                 (reset! text (pad2 (let [t @text] (if (str/blank? t) 0 (js/parseInt t)))))
                 (on-change (js/parseInt @text)))
      :class (cx (css :background-color "#0000" :border-style :none :width "60px" :outline-style :none)
                 digits
                 (css :font-size "54px" :line-height "64.8px")
                 (css :color (v :fg-base-elevated))
                 class)
      :on-change (fn [^js e]
                   (let [t (.. e -target -value)
                         n (min (js/parseInt t) max-value)
                         shown (cond (str/blank? t) ""
                                     (or (= t "00") (= t (str "0" n))) t
                                     :else (str n))]
                     (when (or (str/blank? t) (re-matches #"\d+" t))
                       (reset! text shown)
                       (on-change n)
                       (when (and on-filled (= 2 (count @text))) (on-filled)))))
      :on-key-down (fn [^js e]
                     (.stopPropagation e)
                     (let [el (.-target e)
                           n (js/parseInt (.-value el))
                           caret-start? (and (zero? (.-selectionStart el)) (zero? (.-selectionEnd el)))
                           caret-end? (= (.-selectionStart el) (count (.-value el)))]
                       (case (.-key e)
                         "ArrowUp" (do (.preventDefault e)
                                       (let [m (min (inc n) max-value)] (reset! text (pad2 m)) (on-change m)))
                         "ArrowDown" (do (.preventDefault e)
                                         (let [m (max (dec n) 0)] (reset! text (pad2 m)) (on-change m)))
                         "ArrowRight" (when (and on-right-exit caret-end?) (on-right-exit))
                         "ArrowLeft" (when (and on-left-exit caret-start?) (on-left-exit))
                         "Backspace" (when (and on-left-exit caret-start?) (.preventDefault e) (on-left-exit))
                         "Enter" (on-start)
                         nil)))}]))

(defn- time-editor
  "The minutes and seconds fields. Original: UQh."
  [{:keys [seconds on-start]}]
  (r/with-let [minutes-el (r/atom nil) seconds-el (r/atom nil)
               focus-seconds (fn [] (when-let [el @seconds-el] (.focus el) (js/setTimeout #(.select @seconds-el))))
               focus-minutes (fn [] (when-let [el @minutes-el] (.focus el) (js/setTimeout #(.select @minutes-el))))]
    (let [m (quot seconds 60) s (mod seconds 60)]
      [:div {:class (cx (css :height "69px" :width "144px" :border-color (v :border-base-elevated) :border-width "1px"
                             :border-style :solid :border-radius "2px" :display :flex :align-items :center
                             :justify-content :center)
                        digits (css :font-size "54px" :line-height "64.8px") (css :color (v :fg-base-elevated)))}
       [time-input {:on-filled focus-seconds :input-ref #(when % (reset! minutes-el %)) :on-right-exit focus-seconds
                    :value (pad2 m) :max-value 99 :class (css :text-align :right) :auto-focus true
                    :on-change (fn [v] (flow/dispatch ::state/set-duration-s (+ s (* v 60))))
                    :on-start on-start}]
       ":"
       [time-input {:value (pad2 s) :input-ref #(when % (reset! seconds-el %))
                    :on-change (fn [v] (flow/dispatch ::state/set-duration-s (+ (* m 60) v)))
                    :on-start on-start :on-left-exit focus-minutes :max-value 59}]])))

;; ---------------------------------------------------------------------------
;; Buttons

(defn- start-button
  "Original: $Qh."
  [{:keys [on-click disabled?]}]
  [tooltip {:tooltip "Start timer" :alignment :top :distance 10}
   [button/styled-button {:variant :primary :on-click on-click :class (css :padding "10px 18px") :disabled? disabled?
                          :aria {:label "Start timer"}}
    [button/button-icon :actionbar-play-20]
    [button/centered "Start"]]])

(defn- control-button
  "The round buttons of a running timer. Original: YQh, bRh, dRh, fRh."
  [tip icon-name on-click disabled? class]
  [tooltip {:tooltip tip :alignment :top :distance 10}
   [button/styled-button {:variant :primary :on-click on-click :class class :disabled? disabled? :aria {:label tip}}
    [button/button-icon icon-name]]])

(defn- add-buttons
  "+1, +3 and +5 minutes. Original: oRh."
  [{:keys [on-add disabled?]}]
  [:div {:class (css :width "100%" :display :flex :justify-content :space-between :margin-top "5px")}
   (for [[label s] [["+1 min" 60] ["+3 min" 180] ["+5 min" 300]]]
     ^{:key s}
     [button/styled-button {:variant :secondary :on-click #(on-add s) :disabled? disabled?
                            :class (css :height "28px" :width "73px" :padding 0)}
      label])])

(defn- presets
  "Original: jRh."
  [{:keys [on-preset on-custom]}]
  [:div {:class (css :padding "16px")}
   [:div {:class (css :display :grid :grid-template-columns "repeat(3,1fr)" :gap "10px")}
    (for [[label s] [["1 min" 60] ["2 min" 120] ["5 min" 300] ["10 min" 600] ["15 min" 900]]]
      ^{:key s}
      [button/styled-button {:variant :primary :class (css :height "34px" :padding "8px") :on-click #(on-preset s)} label])
    [button/styled-button {:variant :primary :class (css :height "34px" :padding "8px") :on-click on-custom} "Custom"]]])

(defn- time-and-start
  "The typed time with Start. Original: mRh."
  [{:keys [seconds on-start can-start?]}]
  [row [time-editor {:seconds seconds :on-start on-start}]
   [start-button {:on-click on-start :disabled? (not can-start?)}]])

(defn- clock-and-start
  "The chosen time with Start. Original: nRh."
  [{:keys [seconds on-start can-start?]}]
  [row [clock {:seconds seconds}] [start-button {:on-click on-start :disabled? (not can-start?)}]])

(defn- running-controls
  "Original: pRh."
  [{:keys [disabled? on-pause on-resume on-restart paused? seconds on-stop on-add finished?]}]
  [row
   [clock {:seconds seconds}]
   [:div {:class (css :display :flex :align-items :center)}
    [control-button "Stop timer" :stop-20 on-stop disabled? (css :padding "10px 11px" :margin-right "10px")]
    (cond paused? [control-button "Resume timer" :actionbar-play-20 on-resume disabled? (css :padding "10px 11px")]
          finished? [control-button "Restart timer" :reset-20 on-restart disabled? (css :padding "10px 11px")]
          :else [control-button "Pause timer" :actionbar-pause-20 on-pause disabled? (css :padding "10px 11px")])]
   [add-buttons {:on-add on-add :disabled? (if paused? paused? disabled?)}]])

;; ---------------------------------------------------------------------------
;; The countdown

(defn- countdown
  "Calls (render seconds) as the clock runs down to `end-ms`, ticking each
  second (every 100ms in the last twelve) while the page is visible; each
  time the page is shown or hidden it calls `on-visibility-change`.
  Original: vQh (with tQh)."
  [end-ms on-visibility-change render]
  (r/with-let [left (fn [end] (let [d (- end (state/now-ms))] (if (pos? d) d 0)))
               remaining (r/atom (left end-ms))
               visible? (atom (= "visible" (.-visibilityState js/document)))
               timer (atom nil)
               end (atom end-ms)
               tick (fn tick []
                      (let [ms (left @end)]
                        (reset! remaining ms)
                        (if (and (pos? ms) @visible?)
                          (let [to-boundary (mod ms 1000)]
                            (reset! timer (cond
                                            ;; Far off, the shown second changes at x:500.
                                            (>= ms 12000) (js/setTimeout tick (+ 5 (mod (- ms 500) 1000)))
                                            (<= 500 to-boundary 650) (js/requestAnimationFrame tick)
                                            :else (js/setTimeout tick 100))))
                          (reset! timer nil))))
               cancel! (fn [] (when-let [t @timer] (js/cancelAnimationFrame t) (js/clearTimeout t) (reset! timer nil)))
               on-visibility (fn []
                               (reset! visible? (= "visible" (.-visibilityState js/document)))
                               (if @visible? (tick) (cancel!))
                               (when on-visibility-change (on-visibility-change @visible?)))
               _ (do (.addEventListener js/document "visibilitychange" on-visibility true)
                     (tick))]
    (reset! end end-ms)
    (when @visible? (render (state/seconds @remaining)))
    (finally
      (cancel!)
      (.removeEventListener js/document "visibilitychange" on-visibility true))))

(defn- sounds
  "Ticks as the last ten seconds pass and finishes the timer at zero. Renders
  nothing. Original: tRh."
  [file-id seconds]
  (r/with-let [_ (flow/dispatch ::state/init-sounds)
               last-second (atom nil)]
    (let [s (js/Math.floor seconds)
          previous @last-second]
      (when (not= previous s)
        (reset! last-second s)
        (when (and (< 0 s 11) (some? previous)) (flow/dispatch ::state/play-tick file-id)))
      (when (and (zero? s) (not (<sub ::state/finished? file-id)))
        (flow/dispatch ::state/finish file-id))
      nil)))

;; ---------------------------------------------------------------------------
;; The running timer

(defn- pill
  "The folded timer. Original: VQh."
  [{:keys [file-id] :as vk} seconds]
  [elevated {}
   [button/button
    {:class (cx (css :position :absolute :top "20px" :height "36px" :border-radius "3px"
                     :background-color (v :bg-menu-elevated) :display :flex :align-items :center
                     :justify-content :space-between :padding "8px" :box-shadow (v :shadow-base-elevated)
                     :cursor :pointer :user-select :none)
                [(css "&:focus-visible:not([disabled])" {:outline-color (v :border-focus) :outline-width "2px"
                                                         :outline-style :solid})])
     :style {:right (<sub ::state/right-offset vk)}
     :aria-label "Expand timer"
     :on-click #(flow/dispatch ::state/set-collapsed false)}
    [icon/icon {:icon :timer-20 :color "var(--us-fg-base-elevated-88b39708)"}]
    [clock {:seconds seconds :compact? true :class (css :margin-left "6px")}]
    (when (<sub ::state/paused? file-id) [paused-badge {:compact? true}])]])

(defn- timer-card
  "The timer of the board: its title bar and the controls. Original: rRh."
  [{:keys [file-id] :as vk} seconds]
  (let [paused? (<sub ::state/paused? file-id)
        started? (<sub ::state/started? file-id)
        finished? (<sub ::state/finished? file-id)
        duration (<sub ::state/duration-s)
        readwrite? (<sub :board.state.access/readwrite? vk)
        presets? (<sub ::state/show-presets?)
        editing? (<sub ::state/editing?)
        start! (fn [s] (flow/dispatch ::state/start-timer file-id s))]
    [panel {:class (css :position :absolute :top "20px") :style {:right (<sub ::state/right-offset vk)}}
     [header {:show-back? (let [stopped? (<sub ::state/stopped? file-id)] (and stopped? readwrite? (not presets?)))
              :on-back (fn [] (if (or editing? duration)
                                (flow/dispatch ::state/reset-setup)
                                (flow/dispatch ::state/set-setup true)))
              :paused? paused?
              :show-close? (and (or finished? (not started?)) readwrite?)
              :on-close #(flow/dispatch ::state/close-timer file-id)
              :show-collapse? (and started? (not finished?))
              :show-mute-btn? true}]
     (cond
       started?
       [running-controls {:on-resume #(flow/dispatch ::state/resume-timer file-id)
                          :on-restart #(start! (<sub ::state/total-s file-id))
                          :paused? paused? :seconds seconds :finished? finished?
                          :on-stop #(flow/dispatch ::state/stop-timer file-id)
                          :on-add #(flow/dispatch ::state/add-seconds file-id %)
                          :on-pause #(flow/dispatch ::state/pause-timer file-id)
                          :disabled? (not readwrite?)}]

       presets?
       [presets {:on-preset #(flow/dispatch ::state/set-duration-s %)
                 :on-custom (fn [] (flow/dispatch ::state/set-duration-s 180) (flow/dispatch ::state/set-editing true))}]

       editing?
       [time-and-start {:seconds duration
                        :on-start #(start! (flow/sub @flow/app-db ::state/duration-s))
                        :can-start? (not (or (nil? duration) (zero? duration) (not readwrite?)))}]

       :else
       (let [s (or duration seconds)]
         [clock-and-start {:seconds s :on-start #(start! s)
                           :can-start? (not (or (nil? s) (zero? s) (not readwrite?)))}]))]))

(defn- running-timer
  "Original: uRh."
  [{:keys [file-id] :as vk}]
  (let [end (<sub ::state/end-time-epoch file-id)
        collapsed? (<sub ::state/collapsed? vk)
        remaining-s (<sub ::state/remaining-s file-id)]
    (if end
      ;; A running timer counts down on its own clock; the last seconds tick
      ;; and finish it. (The original reads a ticking clock subscription up to
      ;; twelve seconds out and counts down on its own from there.)
      [countdown end #(flow/dispatch ::state/mute)
       (fn [s] [:<> (when (< s 12) [sounds file-id s]) (if collapsed? [pill vk s] [timer-card vk s])])]
      (if collapsed? [pill vk remaining-s] [timer-card vk remaining-s]))))

(defn timer
  "The board's timer, while it has a session. Original: vRh."
  [{:keys [file-id] :as vk}]
  (when (<sub ::state/session file-id) [running-timer vk]))

;; ---------------------------------------------------------------------------
;; The tool's setup panel

(defn setup-panel
  "Beside the toolbar while the Timer tool is active. Original: xRh."
  [{:keys [file-id] :as vk}]
  (r/with-let [_ (flow/dispatch ::state/init-sounds)]
    (let [presets? (<sub ::state/show-presets?)
          duration (<sub ::state/duration-s)
          can-start? (not (or (nil? duration) (zero? duration)))
          editing? (<sub ::state/editing?)
          start! (fn []
                   (flow/dispatch-sync ::state/start-timer file-id (flow/sub @flow/app-db ::state/duration-s))
                   (flow/dispatch :board.tool.state/unselect-tool)
                   (flow/dispatch ::state/close-setup))]
      [panel {:class (css :position :absolute :top "20px" :left "100px")}
       [header {:show-back? (or editing? (not presets?))
                :on-back (fn [] (flow/dispatch ::state/reset-setup)
                           (when presets? (flow/dispatch :board.tool.state/unselect-tool)))
                :show-close? true
                :on-close (fn [] (flow/dispatch ::state/close-setup) (flow/dispatch :board.tool.state/unselect-tool))
                :show-mute-btn? (not (or editing? presets?))}]
       (cond
         presets?
         [presets {:on-preset #(flow/dispatch ::state/set-duration-s %)
                   :on-custom (fn [] (flow/dispatch ::state/set-duration-s 180) (flow/dispatch ::state/set-editing true))}]
         editing? [time-and-start {:seconds duration :on-start start! :can-start? can-start?}]
         :else [clock-and-start {:seconds duration :on-start start! :can-start? can-start?}])])))

(defmethod toolbar-views/toolbar-views* :timer [vk _ _] [setup-panel vk])
