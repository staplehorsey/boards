(ns board.present.primary.views
  "The Present button in a board's titlebar. Original: Nci (main.js:347414),
  registered as the :board method of file-type-actions* (main.js:505649)."
  (:require [account.userevent.state :as userevent]
            [board.present.primary.state :as primary]
            [board.present.sidebar.views]
            [board.present.state :as present]
            [board.viewport.main.state :as main]
            [common.icon :refer [icon]]
            [file.titlebar.views :as file-titlebar]
            [items.views.titlebar :as titlebar]
            [uni.flow :as flow :refer [<sub]]))

(defn- present-button
  "Toggles the present panel. Original: Nci."
  []
  (let [open? (boolean (<sub ::primary/sidebar-open?))
        vk (<sub ::main/selected-file-viewport-key)]
    [titlebar/group-button {:aria {:label "Present" :expanded open?}
                            :tooltip "Present"
                            :selected? open?
                            :on-click (fn []
                                        (if open?
                                          (flow/dispatch ::primary/close-sidebar)
                                          (do (flow/dispatch ::userevent/track :button-click
                                                             {:name :present-mode
                                                              :context :titlebar
                                                              :slide-count (flow/sub @flow/app-db ::present/slide-count vk)})
                                              (flow/dispatch ::primary/open-sidebar))))}
     [icon {:icon :present-3-20}]]))

;; The comments button that followed (JZh) is hidden in the local app.
(defmethod file-titlebar/file-type-actions* :board [_] [present-button])
