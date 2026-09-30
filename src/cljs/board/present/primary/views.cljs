(ns board.present.primary.views
  "The Present button in a board's titlebar. Original: Nci (main.js:347414),
  registered as the :board method of file-type-actions* (main.js:505649)."
  (:require [common.icon :refer [icon]]
            [file.titlebar.views :as file-titlebar]
            [items.views.titlebar :as titlebar]))

(defn- present-button []
  ;; TODO(port): presentation mode — :board.present.primary.state/sidebar-open?,
  ;; open-sidebar/close-sidebar, and the :present-mode button-click tracking
  ;; with the slide count.
  [titlebar/group-button {:aria {:label "Present" :expanded false}
                          :tooltip "Present"
                          :selected? false
                          :on-click (fn [] nil)}
   [icon {:icon :present-3-20}]])

;; The comments button that followed (JZh) is hidden in the local app.
(defmethod file-titlebar/file-type-actions* :board [_] [present-button])
