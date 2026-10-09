(ns app.pane.views
  "One pane: registers itself while mounted, tracks its size, and renders its
  content by pane type. Original: ade (main.js:232986), pane-content*."
  (:require [app.pane.layout.debug.state]
            [app.pane.state]
            [common.tooltip :refer [tooltip]]
            [common.resize :as resize]
            [reagent.core]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(defonce pane-context (react/create-context "pane" nil))
(defonce pane-size-context (react/create-context "pane-size" nil))

(defn pane-dom-id [{:keys [pane-id]}] (name pane-id))

(defmulti pane-content*
  "The content of a pane, by :pane-type."
  :pane-type)
(defmethod pane-content* :default [_] nil)

(defn- pane-content [pane] (pane-content* pane))

(def ^:private debug-class
  "Original: Uce."
  (str (gensym "debug")))

(defn- debug-overlay
  "The pane's id in its corner, with the pane record as a tooltip. Original:
  Vce, shown behind :app.pane.layout.debug.state/show-debug-overlay?."
  [{:keys [pane-id] :as pane}]
  (when (flow/<sub :app.pane.layout.debug.state/show-debug-overlay?)
    [:div {:class (cx debug-class
                      (css :position :absolute :bottom 0 :left 0 :z-index 9999 :font-weight 500 :padding-block "4px"
                           :padding-inline "8px" :display :flex :gap "6px" :pointer-events :none)
                      [(css "&>*" {:pointer-events :auto})])}
     [tooltip {:tooltip (pr-str pane) :alignment :top :distance 10}
      [:div {:class (css :user-select :none)} (str pane-id)]]]))

(defn- pane-impl [{:keys [pane-id] :as pane} active?]
  (let [[size set-size!] (react/use-state nil)
        el (react/use-ref nil)
        context (react/use-memo (fn [] {:pane pane :active? active?}) #js [pane active?])
        measure! (fn []
                   (when-let [node (.-current el)]
                     (let [r (.getBoundingClientRect node) size {:width (.-width r) :height (.-height r)}]
                       ;; The same size keeps the same value: the pane and its content
                       ;; don't render again.
                       (when (and (pos? (:width size)) (pos? (:height size)))
                         (set-size! (fn [old] (if (= old size) old size)))))))]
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
