(ns local.tour
  "A short first-run tour: a few cards pointing at the toolbar, the board
  menu (export), the My boards menu (export all, import, the sample board
  and this tour) and workspace settings (with a server). The last card
  offers the sample board (local.sample).

  It shows once, on the first visit, and never in parity runs (`?parity`).
  It never blocks the app: there is no backdrop, and a click anywhere
  outside the card (or Escape) ends it. My boards menu → Take the tour (or
  the desktop app's Help menu) shows it again."
  (:require [common.button :as button]
            [local.sample :as sample]
            [onboarding.tour.state :as onboarding]
            [reagent.core :as r]
            [reagent.dom.client :as rdc]
            [ai.chat.state]
            [debug.sidebar.state]
            [uni.flow :as flow]))

(def ^:private seen-key "boards.tour.seen")

(defn- my-boards-link
  "The My boards row of the sidebar."
  []
  (some #(when (= "My boards" (.trim (.-textContent ^js %))) %)
        (array-seq (js/document.querySelectorAll "[id^=navbar] a"))))

(def steps
  "Each step points at the first visible element its :anchors finds (CSS
  selectors, or a function); a step whose element isn't on screen is
  skipped. The last step offers the sample board."
  [{:id :toolbar
    :anchors ["[aria-description=\"Sticky note\"]"]
    :side :right
    :title "Add anything from the toolbar"
    :body "Sticky notes, shapes, connectors, text, mind maps, drawing and sections. Every tool has a one-key shortcut: N adds a sticky note, T adds text."}
   {:id :board-menu
    :anchors ["[data-wc=titlebar-overflow]"]
    :side :bottom
    :title "Export a board"
    :body "This menu saves the board (or a folder) as a .boards file. The same file opens in the desktop app, on any Boards server and in a browser."}
   {:id :my-boards
    :anchors [my-boards-link]
    :side :right
    :title "The My boards menu"
    :body "Right-click My boards to export all your boards, import a .boards file, open the sample board or take this tour again."}
   {:id :settings
    :anchors ["[aria-label=\"Workspace menu\"]"]
    :side :right
    :title "Settings"
    :body "Members, teams, sign-in, domains, and export and import of the whole workspace are in the workspace menu → Settings."}])

(defonce ^:private state (r/atom nil)) ; {:steps [...] :index n}, nil when hidden
(defonce ^:private tick (r/atom 0))

(defonce ^:private parity-run
  ;; Read as the app loads: opening an item puts its address in the bar without the query, which
  ;; happens before the tour is installed.
  (.has (js/URLSearchParams. js/location.search) "parity"))

(defn- parity-run? [] parity-run)

(defn- storage-get [k] (try (js/localStorage.getItem k) (catch :default _ nil)))
(defn- storage-set! [k v] (try (js/localStorage.setItem k v) (catch :default _ nil)))

(defn- visible-rect
  "The bounding rect of the first visible element matching one of
  `selectors`, or nil."
  [selectors]
  (some (fn [anchor]
          (some (fn [^js el]
                  (let [r (.getBoundingClientRect el)]
                    (when (and (pos? (.-width r)) (pos? (.-height r))
                               (< (.-left r) js/window.innerWidth) (< (.-top r) js/window.innerHeight))
                      r)))
                (if (fn? anchor)
                  (some-> (anchor) vector)
                  (array-seq (js/document.querySelectorAll anchor)))))
        selectors))

(defn- available-steps []
  (filterv #(visible-rect (:anchors %)) steps))

(defn finish!
  "Hides the tour and remembers that it was seen."
  []
  (storage-set! seen-key "1")
  (reset! state nil))

(defn start!
  "Shows the tour from its first step."
  []
  (let [found (available-steps)]
    (reset! state {:steps (if (seq found) found [(first steps)]) :index 0})))

(def ^:private card-width 300)
(def ^:private gap 12)

(defn- card-position
  "Where the card goes for anchor rect `r` on `side`, kept on screen and off
  the side panels."
  [^js r side]
  ;; The side panels (the agent, the debug sidebar) take the right of the window: the card
  ;; stays left of them, over the board it points into.
  (let [db @flow/app-db
        w (- js/window.innerWidth
             (or (flow/sub db :ai.chat.state/current-sidebar-width) 0)
             (or (flow/sub db :debug.sidebar.state/current-sidebar-width) 0))
        h js/window.innerHeight
        clamp (fn [v lo hi] (max lo (min v hi)))
        [left top] (if-not r
                     [(/ (- w card-width) 2) (/ h 3)]
                     (case side
                       :right [(+ (.-right r) gap) (.-top r)]
                       :bottom [(- (.-left r) 16) (+ (.-bottom r) gap)]
                       [(.-left r) (+ (.-bottom r) gap)]))]
    {:left (clamp left 8 (- w card-width 8)) :top (clamp top 8 (- h 200))}))

(defn- tour-card []
  @tick
  (when-let [{:keys [steps index]} @state]
    (let [{:keys [title body side anchors]} (get steps index)
          last? (= index (dec (count steps)))
          rect (visible-rect anchors)]
      [:div {:role :dialog :aria-label "Tour" :data-wc "tour"
             :style (merge (card-position rect side)
                           {:position :fixed :z-index 10000 :width card-width :box-sizing :border-box
                            :padding "16px" :border-radius "10px" :background "#1b2129" :color "#f4f6f8"
                            :box-shadow "0 8px 28px rgba(0,0,0,.28)" :font-family "Dinsical,system-ui,sans-serif"
                            :font-size "14px" :line-height 1.45})}
       [:div {:style {:display :flex :align-items :baseline :justify-content :space-between :gap "8px"}}
        [:div {:style {:font-weight 600 :font-size "15px"}} title]
        [:span {:style {:color "#9aa5b1" :font-size "12px" :white-space :nowrap}}
         (str (inc index) " of " (count steps))]]
       [:p {:style {:margin "8px 0 14px"}} body]
       [:div {:style {:display :flex :gap "8px" :justify-content :flex-end :flex-wrap :wrap}}
        [:button {:type :button :on-click finish!
                  :style {:margin-right :auto :background :none :border :none :color "#9aa5b1" :cursor :pointer
                          :font :inherit :padding "4px 0"}}
         (if last? "Close" "Skip tour")]
        (when (and last? (sample/available?))
          [button/styled-button {:variant :secondary :size :s
                                 :on-click (fn [] (finish!) (sample/open!))}
           "Open the sample board"])
        (if last?
          [button/styled-button {:variant :primary :size :s :on-click finish!} "Done"]
          [button/styled-button {:variant :primary :size :s :on-click #(swap! state update :index inc)} "Next"])]])))

(defn- outside-click [^js e]
  (when (and @state (not (some-> (.-target e) (.closest "[data-wc=tour]"))))
    (finish!)))

(defn- on-key [^js e]
  (when (and @state (= "Escape" (.-key e)))
    (finish!)))

(defonce ^:private root (atom nil))

(defn install!
  "Mounts the tour and, on a first visit, starts it once the app has drawn."
  []
  (when-not (or @root (parity-run?))
    (let [el (js/document.createElement "div")]
      (set! (.-id el) "boards-tour")
      (.append js/document.body el)
      (reset! root (rdc/create-root el))
      (rdc/render @root [tour-card])
      (.addEventListener js/document "pointerdown" outside-click true)
      (.addEventListener js/document "keydown" on-key true)
      (.addEventListener js/window "resize" #(swap! tick inc))
      ;; Follows its anchor while the layout settles (sidebar, panels).
      (js/setInterval #(when @state (swap! tick inc)) 500)))
  (when-not (or (parity-run?) (storage-get seen-key))
    ;; Starts once the board has drawn (its toolbar and menu are on screen),
    ;; or after a few seconds with whatever is there.
    (letfn [(attempt [tries]
              (cond
                (storage-get seen-key) nil
                ;; A tour of the app's (someone invited to a board) comes first.
                (onboarding/tour-ahead? @flow/app-db) nil
                (or (>= (count (available-steps)) 3) (zero? tries)) (when (seq (available-steps)) (start!))
                :else (js/setTimeout #(attempt (dec tries)) 300)))]
      (js/setTimeout #(attempt 20) 600))))
