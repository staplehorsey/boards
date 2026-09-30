(ns navbar.views
  "The sidebar (navbar) and its toggle button. Original: nyh, KZe, OZe, uZe,
  tyh, zyh (main.js:304339, 249046, 249097)."
  (:require [app.api]
            [app.root.state]
            [common.hover :refer [hoverable]]
            [common.tooltip :refer [tooltip]]
            [navbar.state :as navbar]
            [red.content-size]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(defn- toggle-button
  "Desktop sidebar toggle: pins the sidebar open or closed."
  []
  (let [pressed (react/use-ref false)
        [recently-toggled? set-recently-toggled!] (react/use-state false)
        visible? (flow/<sub ::navbar/navbar-visible?)
        pinned-visible? (flow/<sub ::navbar/pinned-navbar-visible?)
        tip (cond pinned-visible? "Close sidebar" visible? "Lock sidebar open")]
    ;; Suppress the focus ring briefly after the sidebar toggles.
    (react/use-effect (fn []
                        (set-recently-toggled! true)
                        (let [t (js/setTimeout #(set-recently-toggled! false) 200)]
                          #(js/clearTimeout t)))
                      #js [visible?])
    [tooltip {:alignment :bottom :tooltip tip :shortcut (when tip "defmod-e") :distance 12}
     [:div {:class (css :display :flex :position :absolute :top "8px" :left "12px" :z-index 996)}
      [hoverable {:hover- navbar/navbar-toggle-hover}
       [:button {:class (cx (css :user-select :none :display :flex :width "32px" :height "32px" :border-radius "4px" :cursor :pointer)
                            (if recently-toggled?
                              (css :outline-style :none)
                              (css "&:focus-visible" {:outline-width "4px" :outline-style :solid
                                                      :outline-color "var(--fancy-focus-ring-color,var(--border-focus))"
                                                      :outline-offset "var(--fancy-focus-ring-offset,-.5px)"}
                                   "@media (resolution<2x) &:focus-visible" {:outline-offset "var(--fancy-focus-ring-offset,-1px)"})))
                 :aria-label (when (nil? (flow/<sub :app.root.state/modal-view-id))
                               (if visible? "Close sidebar" "Open sidebar"))
                 :on-mouse-down #(.preventDefault %)
                 :on-mouse-up (fn [] (set! (.-current pressed) true)
                                (js/setTimeout #(set! (.-current pressed) false) 100))
                 :on-click (fn []
                             ;; TODO(port): jrd (tooltip dismissal on click).
                             (if (and (.-current pressed) (not visible?))
                               (flow/dispatch ::navbar/show-navbar)
                               (flow/dispatch ::navbar/toggle-pinned)))}]]]]))

(defn- mobile-toggle-button []
  (let [visible? (flow/<sub ::navbar/navbar-visible?)]
    [:div {:class (css :display :flex :position :absolute :top "8px" :left "12px" :z-index 996)}
     [:button {:class (css :user-select :none :display :flex :width "32px" :height "32px")
               :aria-label (if visible? "Close sidebar" "Open sidebar")
               :on-click #(flow/dispatch (if visible? ::navbar/hide-navbar ::navbar/show-navbar))}]]))

;; TODO(port): the navbar body (uZe): workspace header, create button, item
;; tree, trash link, resize handle.
(defn- navbar [] nil)

(defn navbar-and-toggle []
  (when (flow/<sub :app.api/logged-in?)
    [:<>
     (if (flow/<sub :red.content-size/mini?) [mobile-toggle-button] [:f> toggle-button])
     [navbar]]))

;; TODO(port): the defmod-e keyboard binding (tyh → f1) and the toggle-navbar
;; command registration (zyh → DV). Neither renders DOM.
(defn toggle-shortcut [] nil)
(defn toggle-command [] nil)
