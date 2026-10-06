(ns board.canvas.views
  "The board canvas: its container (sizing, viewport registration) and the
  <canvas> with its Unicanvas renderer and facets. Original: pZh, mZh, kZh
  (main.js:341745-341900)."
  (:require [board.history.state]
            [common.loader :as loader]
            ["/red/canvas/index.js" :as unicanvas]
            [workspace.state.integrations]
            [app.pane.views :as pane-views]
            [board.canvas.facet :as facet]
            [board.canvas.facets.color-map :as color-map]
            [board.canvas.facets.debug :as debug]
            [board.canvas.facets.grid :as grid]
            [board.canvas.facets.image :as image]
            [board.canvas.facets.objects :as objects]
            [board.canvas.facets.movement :as movement]
            [board.canvas.facets.placeholder :as placeholder]
            [board.canvas.facets.present :as present]
            [board.canvas.facets.stats :as stats]
            [board.canvas.facets.viewport :as viewport-facet]
            [board.canvas.views.overlay :as overlay]
            [board.viewport.state :as viewport]
            [reagent.core :as r]
            [red.platform :as platform]
            [red.react :as react]
            [theme.model.token :as token]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn surface-attrs [{:keys [viewport-id]}]
  {"data-canvas-surface" (str "canvas-surface-" viewport-id)})

(defn- create-instance
  "Promise of a renderer instance on `canvas` with the board facets. Original: kZh."
  [canvas vk {:keys [background-color on-ready embed?]}]
  (-> (facet/create-renderer canvas {:backgroundColor background-color
                                     :imagePlaceholderBackgroundColor "rgba(0, 0, 0, 0.05)"})
      (.then (fn [^js uc]
               (let [instance (-> {:viewport-key vk :uc uc :facets [] :ready? false}
                                  viewport-facet/add
                                  color-map/add
                                  (cond-> (not embed?) stats/add)
                                  image/add
                                  grid/add
                                  present/add)
                     ;; TODO(port): blocked: the tip facet (UYh) highlights the ids a tip points at
                     ;; (y5d), and there is no tip state to read them from.
                     _ (.setHidden (unicanvas/createRectLayer uc))
                     instance (assoc instance
                                     :sprite-layer (unicanvas/createSpriteLayer
                                                    uc (clj->js (if platform/ios?
                                                                  {:tileSize 512 :forceDirectDrawScaleThreshold 1
                                                                   :warmViewportRatio 1 :maxCachedTiles 256
                                                                   :delayedDirtyRedraw true}
                                                                  {})))
                                     :frame-label-layer (unicanvas/createLabelLayer uc))]
                 ;; The history facet (CYh/yYh): the objects facet draws the selected
                 ;; change's snapshot in history mode. The original draws it in
                 ;; layers of its own, the live ones veiled (70%) beneath the past ones; here the
                 ;; past ones swap into the objects' layer and the current state is the faint
                 ;; objects beneath (sync-ghosts!).
                 (-> instance
                     debug/add
                     (objects/add on-ready)
                     placeholder/add
                     movement/add))))))

(defn- canvas
  "Original: mZh."
  [vk {:keys [canvas-style] :as opts}]
  (let [canvas-ref (react/use-ref nil)
        instance (react/use-ref nil)
        generation (react/use-ref 0)]
    (react/use-effect
     (fn []
       (when-let [el (.-current canvas-ref)]
         (if-let [current (.-current instance)]
           (.setOnscreenCanvas ^js (facet/uc current) el)
           (let [gen (set! (.-current generation) (inc (.-current generation)))]
             (.then (create-instance el vk opts)
                    (fn [created]
                      (if (= gen (.-current generation))
                        (do (facet/register-instance! created)
                            (set! (.-current instance) created))
                        (facet/dispose-instance! created)))))))
       (fn []
         (set! (.-current instance) (facet/dispose-instance! (.-current instance)))))
     #js [])
    [:canvas {:ref #(set! (.-current canvas-ref) %)
              :data-wc "board-canvas"
              :class (css :position :absolute :inset 0 :width "100%" :height "100%")
              :style canvas-style}]))

(defn- use-register-viewport
  "Registers the viewport while mounted. Original: pff."
  [vk]
  (react/use-effect (fn []
                      (flow/dispatch ::viewport/register-viewport vk)
                      #(flow/dispatch ::viewport/unregister-viewport vk))
                    #js [vk]))

(defn- loading
  "Original: aT."
  []
  [loader/covering {}])

(defn- canvas-container*
  [vk {:keys [container-class loading* on-ready] :as opts}]
  (let [active? (not (false? (:active? (react/use-context pane-views/pane-context))))
        refresh! (react/use-callback #(flow/dispatch ::viewport/refresh-viewport-rect vk :quiet) #js [vk])
        [ready? set-ready!] (react/use-state false)
        el (react/use-ref nil)
        init-requested (react/use-ref false)
        on-ready (react/use-callback (fn []
                                       (set-ready! true)
                                       (flow/dispatch ::viewport/set-canvas-ready vk true)
                                       (when on-ready (on-ready)))
                                     #js [vk on-ready])]
    ;; The original loads integrations from the backlinks panel (B$h), which
    ;; mounts at this point of the board; loaded here until backlinks are ported.
    (react/use-effect (fn [] (flow/dispatch :workspace.state.integrations/ensure-integrations) js/undefined) #js [])
    (use-register-viewport vk)
    (react/use-layout-effect #(when active? (flow/dispatch-sync ::viewport/refresh-viewport-rect vk :quiet)) #js [active? vk])
    (react/use-effect (fn []
                        (let [observer (js/ResizeObserver. refresh!)
                              node (.-current el)]
                          (when node
                            (.observe observer node)
                            (when-let [container (when container-class (.closest node (str "." container-class)))]
                              (.observe observer container)))
                          #(.disconnect observer)))
                      #js [refresh! container-class])
    (react/use-effect (fn []
                        (when active?
                          ;; Capture phase (h_a): scrolling any element, such as a
                          ;; text input, refreshes the rect.
                          (js/window.addEventListener "scroll" refresh! true)
                          #(js/window.removeEventListener "scroll" refresh! true)))
                      #js [active? refresh!])
    (react/use-effect (fn [] #(flow/dispatch ::viewport/set-canvas-ready vk false)) #js [vk])
    (let [restricted? (<sub :board.history.state/restricted-change? (:pane-id vk))
          loading* (or loading* [loading])
          opts (assoc opts
                      :loading* loading*
                      :on-ready on-ready
                      :background-color (token/token-str :canvas :canvas)
                      :canvas-style {:display (when-not ready? :none)})]
      [:div (merge {:id (str "canvas-container-" (:viewport-id vk))
                    :class (cx (css :position :absolute :inset 0 :width "100%" :height "100%"))
                    ;; A change older than the plan's history shows blurred.
                    :style (when restricted? {:filter "blur(12px)"})
                    :ref #(set! (.-current el) %)}
                   (surface-attrs vk))
       (if (<sub ::viewport/viewport-rect-ready? vk)
         [:<>
          ^{:key "canvas"} [:f> canvas vk opts]
          (if ready? ^{:key :overlay} [:f> overlay/overlay vk active?] loading*)]
         ;; Renders before the rect is ready request init once per mount.
         (do (when-not (.-current init-requested)
               (set! (.-current init-requested) true)
               (r/after-render #(flow/dispatch ::viewport/init-viewport vk)))
             loading*))])))

(defn canvas-container
  "Original: pZh."
  ([vk] (canvas-container vk nil))
  ([vk opts] [:f> canvas-container* vk opts]))
