(ns board.video.views
  "The player of a video attachment, over its picture: the video with a bar of controls (skip back,
  play and pause, skip forward, the timeline, the time, the sound, the speed, full screen, download
  and close). It is laid out at most 800 across and scaled to the video's size on the board, so
  its controls keep their proportions. Space, the arrows and F work on it. Original: Ydh/Xdh and
  the player m8h with its controls F7h (main.js:319300-319560)."
  (:require [board.attachment.model :as model]
            [board.attachment.upload :as upload]
            [board.video.state :as state]
            [board.viewport.state]
            [red.react :as react]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private speeds [1 1.25 1.5 2 0.5 0.75])

(defn skip-back-seconds
  "How far the back button goes for a video `duration` seconds long. Original: j7h."
  [duration]
  (cond (<= 180 duration) 10 (<= 60 duration) 5 :else 1))

(defn skip-forward-seconds
  "How far the forward button goes. Original: m7h."
  [duration]
  (cond (<= 180 duration) 30 (<= 60 duration) 10 (<= 30 duration) 5 :else 1))

(defn time-text
  "Seconds as m:ss (h:mm:ss from an hour)."
  [seconds]
  (let [s (js/Math.floor (if (js/isFinite seconds) seconds 0))
        h (quot s 3600) m (quot (rem s 3600) 60) sec (rem s 60)
        two #(if (< % 10) (str "0" %) (str %))]
    (if (pos? h) (str h ":" (two m) ":" (two sec)) (str m ":" (two sec)))))

(defn- icon-button [{:keys [label on-click path width]} & children]
  [:button {:type "button" :aria-label label :title label :on-click on-click
            :style {:all "unset" :cursor "pointer" :width (or width 28) :height 28 :display "flex" :align-items "center"
                    :justify-content "center" :color "#fff" :border-radius 6 :flex-shrink 0}}
   (or (seq children)
       [:svg {:width 20 :height 20 :viewBox "0 0 24 24" :fill "currentColor"} [:path {:d path}]])])

(def ^:private play-path "M8 5v14l11-7z")
(def ^:private pause-path "M6 5h4v14H6zM14 5h4v14h-4z")
(def ^:private back-path "M11 18V6l-8.5 6 8.5 6zm.5-6l8.5 6V6l-8.5 6z")
(def ^:private forward-path "M4 18l8.5-6L4 6v12zm9-12v12l8.5-6L13 6z")
(def ^:private sound-path "M3 9v6h4l5 5V4L7 9H3zm13.5 3A4.5 4.5 0 0 0 14 8v8a4.5 4.5 0 0 0 2.5-4z")
(def ^:private muted-path "M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51A8.796 8.796 0 0 0 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06a8.99 8.99 0 0 0 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z")
(def ^:private fullscreen-path "M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z")
(def ^:private download-path "M5 20h14v-2H5v2zM19 9h-4V3H9v6H5l7 7 7-7z")
(def ^:private close-path "M19 6.4L17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z")

(defn- player-body
  "The video and its controls, `width` by `height` (before scaling), playing attachment `object`."
  [object width height]
  (let [attachment (model/attachment object)
        attachment-id (:attachment-id attachment)
        id (:item-id object)
        video-ref (react/use-ref nil)
        box-ref (react/use-ref nil)
        [src set-src!] (react/use-state nil)
        [failed? set-failed!] (react/use-state false)
        [info set-info!] (react/use-state {:time 0 :duration 0 :paused? true :volume 1 :muted? false :rate 1 :ready? false})
        refresh! (fn []
                   (when-let [^js v (.-current video-ref)]
                     (set-info! {:time (.-currentTime v) :duration (if (js/isFinite (.-duration v)) (.-duration v) 0)
                                 :paused? (.-paused v) :volume (.-volume v) :muted? (.-muted v)
                                 :rate (.-playbackRate v) :ready? (>= (.-readyState v) 1)}))
                   nil)
        skip! (fn [seconds]
                (when-let [^js v (.-current video-ref)]
                  (let [d (if (js/isFinite (.-duration v)) (.-duration v) js/Infinity)]
                    (set! (.-currentTime v) (max 0 (min d (+ (or (.-currentTime v) 0) seconds)))))))
        toggle! (fn []
                  (when-let [^js v (.-current video-ref)]
                    (if (.-paused v) (.catch (.play v) (fn [_] nil)) (.pause v))))
        fullscreen! (fn []
                      (when-let [^js b (.-current box-ref)]
                        (if js/document.fullscreenElement (.exitFullscreen js/document) (.requestFullscreen b))))
        volume! (fn [delta]
                  (when-let [^js v (.-current video-ref)]
                    (set! (.-volume v) (max 0 (min 1 (/ (js/Math.round (* 100 (+ (.-volume v) delta))) 100))))))]
    (react/use-effect
     (fn []
       ;; The address to download the video from: from the server, or the local store.
       (let [cancelled? (atom false)]
         (-> (upload/download-url attachment-id)
             (.then (fn [url] (when-not @cancelled? (set-src! url))))
             (.catch (fn [_] (when-not @cancelled? (set-failed! true)))))
         #(reset! cancelled? true)))
     #js [attachment-id])
    (let [{:keys [time duration paused? volume muted? rate ready?]} info
          back (skip-back-seconds duration)
          forward (skip-forward-seconds duration)
          narrow? (< width 520)]
      [:div {:ref #(set! (.-current box-ref) %)
             :data-wc "video-player" :tab-index 0
             :style {:position "relative" :width width :height height :background "#000" :overflow "hidden" :border-radius 4
                     :outline "none" :font-family "inherit"}
             :on-mouse-down #(.stopPropagation %)
             :on-key-down (fn [^js e]
                            (.stopPropagation e)
                            (case (.-key e)
                              " " (do (.preventDefault e) (toggle!))
                              "ArrowRight" (do (.preventDefault e) (skip! forward))
                              "ArrowLeft" (do (.preventDefault e) (skip! (- back)))
                              "ArrowDown" (do (.preventDefault e) (volume! -0.05))
                              "ArrowUp" (do (.preventDefault e) (volume! 0.05))
                              ("f" "F") (do (.preventDefault e) (fullscreen!))
                              "Escape" nil
                              nil))}
       [:video {:ref #(set! (.-current video-ref) %)
                :src src :auto-play true :plays-inline true :preload "metadata"
                :poster (get-in attachment [:metadata :thumbnail-url])
                :on-click toggle!
                :on-play refresh! :on-pause refresh! :on-time-update refresh! :on-loaded-metadata refresh!
                :on-volume-change refresh! :on-rate-change refresh! :on-duration-change refresh! :on-ended refresh!
                :on-error (fn [_] (set-failed! true))
                :style {:width "100%" :height "100%" :object-fit "contain" :display "block" :background "#000"}}]
       (when failed?
         [:div {:role "alert"
                :style {:position "absolute" :inset 0 :display "flex" :align-items "center" :justify-content "center"
                        :color "#fff" :font-size 14 :background "rgba(0,0,0,0.6)"}}
          "This video can't be played."])
       [:div {:data-wc "video-controls"
              :style {:position "absolute" :left 0 :right 0 :bottom 0 :display "flex" :align-items "center" :gap 4
                      :padding "6px 8px" :background "linear-gradient(transparent, rgba(0,0,0,0.75))" :color "#fff" :font-size 12}}
        [icon-button {:label (str "Skip back " back (if (= 1 back) " second" " seconds")) :path back-path
                      :on-click #(skip! (- back))}]
        [icon-button {:label (if paused? "Play" "Pause") :path (if paused? play-path pause-path) :on-click toggle!}]
        [icon-button {:label (str "Skip forward " forward (if (= 1 forward) " second" " seconds")) :path forward-path
                      :on-click #(skip! forward)}]
        [:input {:type "range" :min 0 :max (max duration 0.001) :step "any" :value (min time (max duration 0.001))
                 :aria-label "Timeline" :disabled (not ready?)
                 :on-change (fn [^js e] (when-let [^js v (.-current video-ref)] (set! (.-currentTime v) (js/parseFloat (.. e -target -value)))))
                 :style {:flex 1 :min-width 40 :accent-color "#fff" :cursor "pointer"}}]
        [:span {:style {:min-width 82 :text-align "center" :font-variant-numeric "tabular-nums"}}
         (str (time-text time) " / " (time-text duration))]
        [icon-button {:label (if (or muted? (zero? volume)) "Unmute" "Mute") :path (if (or muted? (zero? volume)) muted-path sound-path)
                      :on-click (fn [] (when-let [^js v (.-current video-ref)] (set! (.-muted v) (not (.-muted v)))))}]
        (when-not narrow?
          [:input {:type "range" :min 0 :max 1 :step 0.05 :value (if muted? 0 volume) :aria-label "Volume"
                   :on-change (fn [^js e] (when-let [^js v (.-current video-ref)]
                                            (set! (.-muted v) false)
                                            (set! (.-volume v) (js/parseFloat (.. e -target -value)))))
                   :style {:width 56 :accent-color "#fff" :cursor "pointer"}}])
        (when-not narrow?
          [icon-button {:label "Playback rate" :width 40
                        :on-click (fn [] (when-let [^js v (.-current video-ref)]
                                           (let [i (.indexOf (to-array speeds) (.-playbackRate v))]
                                             (set! (.-playbackRate v) (nth speeds (mod (inc i) (count speeds)))))))}
           [:span {:style {:font-size 12 :letter-spacing "-0.02em"}} (str rate "x")]])
        [icon-button {:label "Full screen" :path fullscreen-path :on-click fullscreen!}]
        (when src
          [:a {:href src :download (model/display-name attachment) :aria-label "Download" :title "Download" :target "_blank" :rel "noopener"
               :style {:width 28 :height 28 :display "flex" :align-items "center" :justify-content "center" :color "#fff" :flex-shrink 0}}
           [:svg {:width 20 :height 20 :viewBox "0 0 24 24" :fill "currentColor"} [:path {:d download-path}]]])]
       ;; Close is in the corner, where a narrow bar never cuts it off.
       [:div {:style {:position "absolute" :top 6 :right 6 :background "rgba(0,0,0,0.45)" :border-radius 6}}
        [icon-button {:label "Close" :path close-path :on-click #(flow/dispatch ::state/hide-player id)}]]])))

(defn- player
  "The player of `object`, over its rect."
  [vk object]
  (let [rect (<sub :board.viewport.state/board->viewport-rect vk (get-in object [:data :rect]))
        {:keys [x y width height]} rect
        ;; Laid out 800 across at most (a larger picture scales it up: the controls keep their
        ;; proportions; a smaller one is not scaled down: they would be too small to use).
        c (max (/ width 800) (/ height 800) 1)]
    [:div {:style {:position "absolute" :left x :top y :width width :height height :pointer-events "auto" :isolation "isolate"}}
     [:div {:style {:width (/ width c) :height (/ height c) :transform (str "scale(" c ")") :transform-origin "top left"}}
      [:f> player-body object (/ width c) (/ height c)]]]))

(defn players
  "The players of the video attachments whose play button was pressed. Original: Ydh."
  [vk]
  (let [videos (<sub ::state/videos-with-overlays vk)]
    (when (seq videos)
      (into [:<>]
            (for [object videos]
              ^{:key (str (:item-id object))} [player vk object])))))
