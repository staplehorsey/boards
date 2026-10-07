(ns board.plan.fields
  "Parts of the side fields shared by a card's task page and a note's modal:
  the field button, the color swatch, the card colors and a description
  draft's blocks."
  (:require [editor.core.views.input]
            [theme.model]))

(def colors
  "The colors a card takes."
  [:white :light-gray :silver :default :blue :whimsy-blue :dark-purple :purple :green :dark-green :brown :pale-red
   :red :orange :yellow])

(defn field-button [{:keys [label href on-click]} & children]
  (let [props {:aria-description label
               :class "us-18c54492 us-854b0364 us-571392bc us-68b53c54 us-089367ae us-095ad1d2 us-53606eab us-4bff2973 us-7d5ebb66"
               :style {:background-color "var(--us-bg-raised-fb5336af)" :border "1px solid rgba(15, 23, 31, 0.06)"
                       :box-shadow "rgba(15, 23, 31, 0.06) 0px 2px 3px" :height 40 :width 50}}]
    (into (if href
            [:a (assoc props :href href :on-click (fn [^js e] (.preventDefault e) (when on-click (on-click))))]
            [:button (assoc props :on-click on-click)])
          children)))

(defn swatch [theme color selected? on-click]
  (let [fill (theme.model/csscol (theme.model/resolve-theme theme) color)
        name (get-in theme.model/default-theme [:colors color :name])]
    [:button {:role "radio" :aria-checked selected? :aria-label name :aria-description name :type "button"
              :class "us-089367ae" :on-click on-click}
     [:svg {:width 34 :height 34 :viewBox "0 0 34 34"}
      [:circle {:cx 17 :cy 17 :r 8 :stroke fill :stroke-width 8 :fill (if selected? "#FFFFFF" fill)}]]]))

(defn description-blocks-of
  "The blocks a description draft holds, in order: [[id block] …]."
  [db draft-id]
  (vec (sort-by (comp str :idx val) (get-in db [:editor.core.views.input/drafts draft-id :data :content]))))
