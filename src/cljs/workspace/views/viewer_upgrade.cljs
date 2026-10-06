(ns workspace.views.viewer-upgrade
  "The viewer upgrade menu: what a workspace viewer finds under the Create new
  button, a card that offers to ask the workspace's admins for editor access.
  Original: Mse (the card), jse (its \"Request upgrade to editor\" button), ise
  (the pencil), Gse/Ese/Fse (the hover timers: the card opens 50 ms after the
  pointer enters and closes 500 ms after it leaves; main.js:244444-244640).
  The request itself is workspace.state.role-request."
  (:require [common.button :refer [styled-button]]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.role-request]))

(defn- pencil
  "Original: ise."
  [{:keys [size] :or {size 16}}]
  [:svg {:width size :height size :viewBox "0 0 16 16" :fill "currentColor" :aria-hidden true
         :class (css :flex-shrink 0)}
   [:path {:d "M11.0443 2.17284C11.2748 1.94239 11.6487 1.94239 11.8792 2.17284L13.8272 4.12084C14.0576 4.3513 14.0576 4.72525 13.8272 4.9557L12.5749 6.20799L9.79201 3.42513L11.0443 2.17284Z"}]
   [:path {:d "M11.4617 7.32114L8.67887 4.53827L2.17586 11.0413C2.06326 11.1539 2 11.3066 2 11.4658L2 13.3996C2 13.7312 2.26882 14 2.60042 14H4.53416C4.6934 14 4.84612 13.9367 4.95872 13.8241L11.4617 7.32114Z"}]])

(defn card
  "The card. Original: Mse."
  [{:keys [class style on-mouse-enter on-mouse-leave]}]
  (let [requested? (<sub :workspace.state.role-request/requested?)]
    [:div {:class (cx (css :background-color "oklch(40% .0333 248)" :border-radius "6px" :color "#fff" :padding "16px"
                           :box-shadow "0 1px 2px -.5px #0f12150a,0 2px 6px -.5px #0f121514" :position :absolute
                           :text-align :center :font-size "13px" :line-height "17px")
                      class)
           :style style :role :dialog :aria-label "Request editor access" :data-wc "viewer-upgrade"
           :on-mouse-enter on-mouse-enter :on-mouse-leave on-mouse-leave}
     [styled-button {:variant :primary :tint :purple :size :s :class (css :margin-bottom "12px")
                     :disabled? requested?
                     :on-click #(flow/dispatch :workspace.state.role-request/request-editor-access)}
      [pencil {}]
      [:span {:class (css :margin-left "6px")} (if requested? "Upgrade requested" "Request upgrade to editor")]]
     [:div "Upgrade from a workspace viewer to an editor to create, edit, and share files."
      (when-not requested? " We'll notify your workspace admins.")]]))

(defn hover-card
  "`children` with the card under them while the pointer is over them or the
  card. Original: Gse's props on the button and Mse in the wrapper."
  [{:keys [class]} & children]
  (r/with-let [open? (r/atom false)
               open-timer (atom nil)
               close-timer (atom nil)
               clear! (fn [t] (when @t (js/clearTimeout @t) (reset! t nil)))
               enter! (fn []
                        (clear! close-timer)
                        (clear! open-timer)
                        (reset! open-timer (js/setTimeout (fn [] (reset! open-timer nil) (reset! open? true)) 50)))
               leave! (fn []
                        (clear! open-timer)
                        (clear! close-timer)
                        (reset! close-timer (js/setTimeout (fn [] (reset! close-timer nil) (reset! open? false)) 500)))]
    [:div {:class (cx (css :position :relative) class) :on-mouse-enter enter! :on-mouse-leave leave!}
     (into [:<>] children)
     (when @open?
       [card {:class (css :top "100%" :left "50%" :width "260px" :margin-top "8px" :z-index 10)
              :style {:transform "translateX(-50%)"}
              :on-mouse-enter enter! :on-mouse-leave leave!}])]
    (finally
      (some-> @open-timer js/clearTimeout)
      (some-> @close-timer js/clearTimeout))))
