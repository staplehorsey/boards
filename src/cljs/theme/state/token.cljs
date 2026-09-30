(ns theme.state.token
  "Theme token colors for a file in the current color mode."
  (:require [color-mode.state :as color-mode]
            [theme.model.token :as token]
            [theme.state :as theme]
            [uni.flow :as flow :refer [<sub]]))

(flow/reg-sub ::board-color-map
              (fn [{:keys [color-mode theme]}]
                (if (= :dark color-mode) (token/dark-color-map theme) (token/light-color-map theme)))
              (fn [vk] {:color-mode [::color-mode/effective-color-mode] :theme [::theme/theme (:file-id vk)]}))

(flow/reg-sub ::theme-csscol
              (fn [{:keys [color-mode theme]} _file-id tok color]
                (token/token->csscol tok color theme color-mode))
              (fn [file-id & _] {:color-mode [::color-mode/effective-color-mode] :theme [::theme/theme file-id]}))

(def ^:dynamic *color-mode*
  "Overrides the effective color mode (e.g. when exporting)."
  nil)

(defn theme-csscol
  "CSS color of `tok` for `color` (default :default) in `file-id`'s theme."
  ([file-id tok] (theme-csscol file-id tok :default))
  ([file-id tok color]
   (if-let [mode *color-mode*]
     (token/token->csscol tok color (<sub ::theme/theme file-id) mode)
     (<sub ::theme-csscol file-id tok color))))
