(ns theme.state
  "The theme of a board or page: a :theme child item whose data is the saved
  theme, merged over the defaults (theme.model/resolve-theme)."
  (:require [items.state :as items]
            [theme.model :as m]
            [uni.flow :as flow]))

(flow/reg-sub ::theme-item-id :theme-item-id (fn [parent-id] [::items/parent-woc parent-id]))

(flow/reg-sub ::theme-item
              (fn [{:keys [items theme-item-id]}] (get items theme-item-id))
              (fn [parent-id] {:items [::items/parent-children parent-id]
                               :theme-item-id [::theme-item-id parent-id]}))

(flow/reg-sub ::saved-theme :data (fn [parent-id] [::theme-item parent-id]))

(defn font-family [item] (get-in item [:data :font-family]))

(flow/reg-sub ::theme
              (fn [{:keys [saved-theme font-family]}] (assoc (m/resolve-theme saved-theme) :font-family font-family))
              (fn [parent-id] {:saved-theme [::saved-theme parent-id]
                               :font-family [::items/item-f parent-id font-family]}))
