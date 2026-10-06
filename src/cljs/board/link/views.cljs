(ns board.link.views
  "The popup that asks for a link's address. Original: the :board.link.state/add-board-link
  modal (main.js:498446-498458) over the search input fZd (main.js:231590), its
  results jNg and the choice HAh (main.js:309134, 330349).
  Searching the workspace for items to link to is a server request in the
  original (items.search); here it fails as it does offline: the editor's
  link menu (editor.link.search) searches the items the app holds instead."
  (:require [app.root.views :as root-views]
            [board.link.object :as link]
            [board.link.state :as state]
            [board.link.state.add]
            [search.state]
            [search.state.link]
            [board.viewport.state]
            [clojure.string :as str]
            [common.elevated :refer [elevated]]
            [common.fancy-input :as fancy-input]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [navbar.state]
            [reagent.core :as r]
            [red.content-size]
            [red.keyboard.views :as kb]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- cancel-button
  "Original: the input's clear button (YYd)."
  [{:keys [on-click]}]
  [tooltip {:tooltip "Cancel"}
   [:button {:type :button :tab-index -1 :on-click on-click
             :class (cx "us-0874e10e us-29a0b051 us-69ddd4de us-21b2f230 us-089367ae us-3965c3a6 us-095ad1d2 us-18c54492 us-53606eab us-a7f9494e us-fe7fd53a us-59efa634 us-dba73715 us-75801d75 us-7d9e7126")}
    [:span {:class "us-28e93414"} "Cancel"]
    [icon {:icon :close-16}]]])

(defn- address-result
  "The one result for an address: add it as a link. Original: jNg."
  [{:keys [on-click]}]
  [:div {:class "us-24ea800e us-1f455b90 us-cb974c54"}
   [:div {:class "us-034b54e1"}
    [:button {:role :option :aria-selected true :tab-index -1 :type :button :on-click on-click
              :class "us-f20359b7 us-7fec18f9 us-34abd5e5 us-4286499f us-089367ae us-4bff2973 us-968353c9"}
     [:div {:class "us-65cc9983 us-045bfd03 us-bf33847e us-d00809d2 us-c634c8d5"}
      [:div {:class "us-18c54492 us-095ad1d2 us-4bff2973"}
       [:div {:class "us-095ad1d2 us-f24a24a4 us-18c54492 us-53606eab us-20015dcd"}
        [icon {:icon :link-16 :width 20 :height 20}]]
       [:div {:class "us-dcaaf36d us-8a5ccbd4"}
        [:div {:class "us-86e79ae0 us-cd58744c"} "Add link to web page"]]]]]]])

(defn- failure [message]
  [:h2 {:class "us-bad4b5f1 us-42699ac7 us-c1835335 us-96d6d5eb us-027fc50d us-d57486dc us-e0a3e778"}
   [:div {:class "us-034b54e1"} message]])

(defn- add-link-popup []
  (r/with-let [text- (r/atom "")
               vk (flow/sub @flow/app-db :board.viewport.state/focused-pane-viewport-key)
               close! #(flow/dispatch ::state/close-add-link)
               add! (fn [] (flow/dispatch :board.link.state.add/add-link vk @text-))
               on-change (fn [^js e]
                           (let [v (.. e -target -value)]
                             (reset! text- v)
                             (flow/dispatch :search.state.link/search v)))
               on-key-down (fn [^js e]
                             (when (and (= "Enter" (.-key e)) (link/address? @text-))
                               (.preventDefault e)
                               (add!)))]
    (let [pinned? (<sub :navbar.state/pinned-navbar-visible?)
          width (<sub :navbar.state/navbar-pinned-width)
          height (:height (<sub :red.content-size/viewport-size))
          address? (link/address? @text-)
          error (<sub :search.state/error)]
      [elevated {}
      [:div {:class "us-29a0b051 us-24c305f6 us-095ad1d2 us-e48755e8 us-4c8942f4"
             :style {:left (if pinned? (str "calc(50% + " (/ width 2) "px)") "50%") :top "16vh"}}
       [kb/bindings {"esc" (fn [] (close!) true)} :modal? true]
       [:div {:class "us-1dc007c5 us-5bf337e9 us-702cc24b us-6fad4030 us-095ad1d2 us-4c8942f4 us-4bff2973"
              :style {:visibility :visible :max-height (- height (* 0.16 height) 20)}}
        [:div {:class "us-f24a24a4 us-4bff2973"}
         [fancy-input/fancy-input {:variant :search :auto-focus? true :type :search :auto-complete :off
                                   :spell-check false :placeholder "Search workspace or enter any URL…"
                                   :class "us-22e4953a us-5693fab4 us-886c9cf8" :on-change on-change :on-key-down on-key-down}]
         [cancel-button {:on-click close!}]]
        (cond address? [address-result {:on-click add!}]
              error [failure error])]]])
    ))

(defmethod root-views/modal-view* state/add-link-modal [_ & _] [add-link-popup])
