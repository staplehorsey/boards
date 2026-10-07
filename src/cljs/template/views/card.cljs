(ns template.views.card
  "A template as a card with a thumbnail of it: Use and Preview buttons slide in
  over the thumbnail as the pointer is on it, a click on the card previews the
  template. Used in the templates sidebar (small) and the template browser
  (large). Original: THh over the item card zHh."
  (:require [clojure.string :as str]
            [common.link :refer [link]]
            [folder.views.grid :as grid]
            [items.model :as model]
            [items.url]
            [items.views.meta :as meta]
            [red.router :as router]
            [template.builtin :as builtin]
            [template.builtin.views :as builtin-views]
            [reagent.core :as r]
            [uni.core :refer [cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private sizes
  "The classes that differ with the card's size: the buttons' font, height and
  width, and where they sit without and with the pointer on the card."
  {:small {:button "us-9b995e01 us-2adab29b us-f62f1040"
           :use-away "us-ad12c6a9" :use-hover "us-c8877c96" :preview-away "us-04e08c10" :preview-hover "us-6745dd0a"
           :li "us-12408bdf"}
   :large {:button "us-4dbaa50b us-ea1852eb us-2082a8b9"
           :use-away "us-ca70b653" :use-hover "us-b3de30b3" :preview-away "us-15f2c837" :preview-hover "us-f524fc7d"
           :li nil}})

(def ^:private button-base
  "us-65cc9983 us-5af83944 us-089367ae us-697757cf")

(def ^:private button-tail
  "us-3965c3a6 us-b450bb35 us-467694a5 us-7c7ae000 us-31d0fb16")

(def ^:private overlay-wrap
  "us-88a343ce us-ee4bda16 us-9d804b7b us-095ad1d2 us-18c54492 us-53606eab us-c677d41c us-9289a775 us-e2682575 us-29a0b051 us-08050d55")

(defn card
  "[card {:template item :size :small|:large :on-use fn :on-preview fn}]: `on-use`
  and `on-preview` are called with the template."
  [{:keys [template size on-use on-preview] :or {size :large}}]
  (r/with-let [hover? (r/atom false)]
    (let [hover @hover?
          {:keys [button use-away use-hover preview-away preview-hover] :as sz} (sizes size)
          label (model/item-label template)
          style {:aspect-ratio "300 / 157"}]
      [:li {:class (cx "us-2f32db7d us-09e5a57a us-bb3272d9 us-65cc9983 us-095ad1d2 us-4c8942f4 us-d98ead1f us-4bff2973" (:li sz))
            :on-mouse-enter #(reset! hover? true)
            :on-mouse-leave #(reset! hover? false)
            :on-focus #(reset! hover? true)
            :on-blur #(reset! hover? false)}
       [:span {:class (cx overlay-wrap "us-7cf65533") :style style}
        [:button {:type :button :data-arrow-key-focusable true
                  :class (cx button-base button button-tail (when-not hover "us-ef238612") "us-4cda0f7c"
                             (if hover use-hover use-away)
                             "us-98bca82b us-6e6dc28a us-aafc85dd us-43792061 us-27c07008 us-193fa91d us-399dbe41 us-23d15ea3 us-5d2f0bd5")
                  :on-click #(on-use template)}
         "Use"]]
       [link {:href (if (builtin/builtin? template) "#" (router/path (<sub :items.url/labeled-route template)))
              :draggable true :data-wc "item-card"
              :class "us-16168584 us-70ba5c6d us-193fa91d us-65cc9983 us-095ad1d2 us-4c8942f4 us-d98ead1f us-3965c3a6 us-14d2eb58"
              :on-click (fn [^js e]
                          (when (and (zero? (.-button e)) (not (or (.-metaKey e) (.-ctrlKey e) (.-shiftKey e) (.-altKey e))))
                            (.preventDefault e)
                            (on-preview template)))}
        [grid/card-label {:text (if (str/blank? label) "untitled" label)
                          :icon [meta/item-icon template]
                          :class (if (str/blank? label) "us-41de6933" "us-68b53c54")}]
        [grid/card-thumbnail
         [:<>
          (if (builtin/builtin? template) [builtin-views/card-picture template] [grid/item-thumbnail template])
          [:span {:class (cx "us-697757cf us-95a8f4e2 us-1b811766" (when-not hover "us-ef238612")
                             "us-29a0b051 us-0b3f6bfc us-7c7ae000 us-31d0fb16")}]]]
        [:span {:class overlay-wrap :style style}
         [:span {:class (cx button-base button button-tail (when-not hover "us-ef238612") "us-4cda0f7c"
                            (if hover preview-hover preview-away)
                            "us-74dc83da us-6f1b1df9 us-27c07008 us-193fa91d us-68b53c54 us-3a287d28")}
          "Preview"]]]])))
