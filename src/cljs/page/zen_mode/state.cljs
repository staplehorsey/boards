(ns page.zen-mode.state
  "A doc's focus mode (zen mode): the page shows only the text, with an exit
  button and an options menu. The options are full screen (when the browser
  has it), paragraph focus (the paragraphs beside the one being written dim)
  and typewriter mode (the text scrolls to keep the caret where it is); they
  are kept in the user's settings, all on until switched off. Original:
  page.zen-mode.state (zen-mode? GWf, set-zen-mode FWf, zen-mode-options IWf,
  update-zen-mode-option JWf, fullscreen-supported? KWf, fullscreen-enabled?
  LWf, fullscreen-active? NWf, paragraph-focus-active? RWf,
  typewriter-active? UWf; main.js:283166-283212, 478731-478747) and its
  fullscreen helpers (S0c, T0c, P0c, O0c; main.js:214482-214507)."
  (:require [account.state.user :as user]
            [file.state.titlebar]
            [navbar.api]
            [uni.flow :as flow]))

(defonce ^:private fullscreen-listener (atom nil))

(flow/reg-sub ::any-zen-mode?
              (fn [db] (boolean (some true? (vals (::zen db))))))

;; While a doc is in focus mode the app's chrome hides: the titlebar and the
;; navbar. Original: the registrations of :page.zen-mode.state/zen-mode? as an
;; input of the hide-titlebar? and force-hide-navbar? subscriptions.
(flow/reg-multi-sub-input :file.state.titlebar/hide-titlebar? ::zen-mode? [::any-zen-mode?])
(flow/reg-multi-sub-input :navbar.api/force-hide-navbar? ::zen-mode? [::any-zen-mode?])

(flow/reg-sub ::zen-mode?
              ;; Whether doc `item-id` is in focus mode. Original: GWf.
              (fn [db item-id] (boolean (get-in db [::zen item-id]))))

(defn- assoc-zen-mode [db item-id zen?]
  (assoc-in db [::zen item-id] (boolean zen?)))

(flow/reg-sub ::zen-mode-options
              ;; Original: IWf (the user's :docs-focus-mode settings).
              (fn [data] (or (get data :docs-focus-mode) {}))
              [::user/user-data []])

(def option-defaults
  "Each option is on until the user switches it off. Original: the toggles of
  MYf (LYf passes :default true)."
  {:fullscreen? true :p-focus? true :typewriter? true})

(defn- option [options k] (get options k (option-defaults k)))

(defn update-zen-mode-option
  "Original: JWf."
  [db k value]
  (user/update-user-data db [:docs-focus-mode k] (boolean value)))

(flow/reg-event ::update-zen-mode-option update-zen-mode-option)

(defn- touch-device?
  "Whether the device has a touch screen. Original: bH."
  []
  (boolean (or (some-> js/navigator .-maxTouchPoints pos?)
               (some-> js/window (.matchMedia "(any-pointer:coarse)") .-matches))))

(defn fullscreen-supported?
  "The browser can show a page full screen, and the device is not one with a
  touch screen. Original: KWf (screenfull's isEnabled, not touch)."
  []
  (boolean (and (exists? js/document) (.-fullscreenEnabled js/document) (not (touch-device?)))))

(flow/reg-sub ::fullscreen-supported? (fn [_] (fullscreen-supported?)))

(flow/reg-sub ::fullscreen-enabled?
              ;; Original: LWf.
              (fn [{:keys [options]} _] (boolean (and (fullscreen-supported?) (option options :fullscreen?))))
              {:options [::zen-mode-options]})

(flow/reg-sub ::fullscreen-active?
              ;; Original: NWf: zen mode with full screen on.
              (fn [{:keys [zen? enabled?]} _] (boolean (and zen? enabled?)))
              (fn [item-id] {:zen? [::zen-mode? item-id] :enabled? [::fullscreen-enabled?]}))

(flow/reg-sub ::paragraph-focus-active?
              ;; Original: RWf.
              (fn [{:keys [zen? options]} _] (boolean (and zen? (option options :p-focus?))))
              (fn [item-id] {:zen? [::zen-mode? item-id] :options [::zen-mode-options]}))

(flow/reg-sub ::typewriter-active?
              ;; Original: UWf.
              (fn [{:keys [zen? options]} _] (boolean (and zen? (option options :typewriter?))))
              (fn [item-id] {:zen? [::zen-mode? item-id] :options [::zen-mode-options]}))

(defn- stop-listening! []
  (when-let [f @fullscreen-listener]
    (.removeEventListener js/document "fullscreenchange" f)
    (reset! fullscreen-listener nil)))

(defn enter-fullscreen!
  "Shows element `el` (the doc) full screen; `on-exit` runs when the user
  leaves it (Esc). Original: S0c (P0c)."
  [^js el on-exit]
  (when (fullscreen-supported?)
    (stop-listening!)
    (let [f (fn []
              (when-not (.-fullscreenElement js/document)
                (stop-listening!)
                (when on-exit (on-exit))))]
      (reset! fullscreen-listener f)
      (.addEventListener js/document "fullscreenchange" f)
      (some-> (.requestFullscreen (or el (.-documentElement js/document))) (.catch (fn [_] nil))))))

(defn exit-fullscreen!
  "Original: T0c (without the callback when `skip-callback?`, O0c)."
  []
  (when (fullscreen-supported?)
    (when (.-fullscreenElement js/document)
      (stop-listening!)
      (some-> (.exitFullscreen js/document) (.catch (fn [_] nil))))))

(defn zen-element-id
  "The id of the element shown full screen. Original: zYf."
  [item-id]
  (str "fs-" item-id))

(defn- enter-zen-mode
  "Starts focus mode; with full screen on and supported, the doc goes full
  screen too, and leaving that leaves focus mode. Original: DYf's click."
  [db item-id]
  (let [db (assoc-zen-mode db item-id true)]
    (when (flow/sub db ::fullscreen-enabled?)
      (js/setTimeout #(enter-fullscreen! (js/document.getElementById (zen-element-id item-id))
                                         (fn [] (flow/dispatch ::set-zen-mode item-id false)))
                     0))
    db))

(defn- exit-zen-mode
  "Leaves focus mode (and full screen). Original: VWf."
  [db item-id]
  (when (fullscreen-supported?) (exit-fullscreen!))
  (assoc-zen-mode db item-id false))

(defn set-zen-mode
  "Starts or leaves focus mode. Original: FWf (with DYf and VWf around it)."
  [db item-id zen?]
  (if zen? (enter-zen-mode db item-id) (exit-zen-mode db item-id)))

(flow/reg-event ::set-zen-mode set-zen-mode)
