(ns app.pane.views
  "One pane: registers itself while mounted, tracks its size, and renders its
  content by pane type. Original: ade (main.js:232986), pane-content*."
  (:require [app.pane.state]
            [common.resize :as resize]
            [reagent.core :as r]
            [red.react :as react]
            [uni.core :refer [css]]
            [uni.flow :as flow]))

(defonce pane-context (react/create-context "pane" nil))
(defonce pane-size-context (react/create-context "pane-size" nil))

(defn pane-dom-id [{:keys [pane-id]}] (name pane-id))

(defmulti pane-content*
  "The content of a pane, by :pane-type."
  :pane-type)
(defmethod pane-content* :default [_] nil)

(defn- pane-content [pane] (pane-content* pane))

;; TODO(port): the pane layout debug overlay (Vce, behind
;; :app.pane.layout.debug.state/show-debug-overlay?).
(defn- debug-overlay [_] nil)

(defn- pane-impl [{:keys [pane-id] :as pane} active?]
  (let [[size set-size!] (react/use-state nil)
        el (react/use-ref nil)
        context (react/use-memo (fn [] {:pane pane :active? active?}) #js [pane active?])
        measure! (fn []
                   (when-let [node (.-current el)]
                     (let [r (.getBoundingClientRect node) size {:width (.-width r) :height (.-height r)}]
                       (when (and (pos? (:width size)) (pos? (:height size))) (set-size! size)))))]
    (react/use-effect (fn []
                        (flow/dispatch :app.pane.state/register-pane pane)
                        #(flow/dispatch :app.pane.state/unregister-pane pane-id))
                      #js [pane-id])
    (react/use-layout-effect measure! #js [])
    (react/use-layout-effect #(when active? (measure!)) #js [active?])
    [react/provider {:context pane-context :value context}
     [react/provider {:context pane-size-context :value size}
      [resize/observer {:on-resize measure!}
       [:div {:class (css :display :flex :flex 1 :max-width "100%" :flex-direction :column-reverse :align-items :stretch
                          :position :relative :background-color "#fff")
              :id (pane-dom-id pane)
              :ref #(set! (.-current el) %)}
        [pane-content pane]
        [debug-overlay pane]]]]]))

(defn pane
  "[pane pane-record {:active? bool}]"
  ([pane-record] (pane pane-record nil))
  ([pane-record {:keys [active?] :or {active? true}}]
   (when pane-record
     ^{:key (:pane-id pane-record)} [:f> pane-impl pane-record active?])))

(defn narrower-than?
  "Hook: whether the current pane is narrower than `width` (nil until measured).
  Original: bde."
  [width]
  (when-let [size (react/use-context pane-size-context)]
    (< (:width size) width)))
