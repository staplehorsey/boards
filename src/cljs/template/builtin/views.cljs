(ns template.builtin.views
  "The picture of a built-in template: its objects drawn as an image (template.builtin), in a card
  or, larger, in the browser's preview."
  (:require [color-mode.state]
            [template.builtin :as builtin]
            [uni.core :refer [css]]
            [uni.flow :refer [<sub]]))

(defn card-picture
  "The picture a template card shows, like a board's thumbnail."
  [item]
  (let [_ (<sub :color-mode.state/effective-color-mode)
        _ (builtin/refresh-image! item :card)]
    (when-let [url (:url (get @builtin/images [(:item-id item) :card]))]
      [:div {:class (css :background-size :cover "us-276da2af")
             :style {:background-image (str "url(" url ")") :padding-bottom "52.3333%"}}])))

(defn preview-picture
  "The large picture of a template for the browser's preview."
  [item]
  (let [_ (<sub :color-mode.state/effective-color-mode)
        _ (builtin/refresh-image! item :preview)]
    (when-let [url (:url (get @builtin/images [(:item-id item) :preview]))]
      [:img {:src url :alt (get-in item [:data :title]) :data-wc "builtin-template-picture"
             :style {:width "100%" :height "100%" :object-fit "contain" :display "block"}}])))
