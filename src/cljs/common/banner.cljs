(ns common.banner
  "The owl's speech bubble used by the app's error pages, and its text link.
  Original: Vme (with Tme, the owl) and Wme (main.js:243223, 243264, 462386)."
  (:require [uni.core :refer [css cx]]))

(defn owl
  "The owl image. Original: Tme."
  [& [style]]
  [:img {:data-wc "owl-error" :src "/s/images/owl_59303a0767cc0b8ddce48f81b3daf07c.svg"
         :class (css "us-20015dcd" "us-96d5ddad" "us-b9f99021")
         :style style}])

(defn text-link
  "Underlined text link. Original: Wme."
  [{:keys [class] :as props} text]
  [:a (assoc props :class (cx (css "us-68b53c54" "us-3b5f1bd5" "us-a92fdbcb" "us-2e2af520" "us-ac17b821" "us-f5619ca5")
                              class))
   text])

(defn callout
  "The owl beside a bubble holding `children`. Original: Vme."
  [{:keys [class style bubble-bg-color]} & children]
  (let [bg (or bubble-bg-color "var(--us-bg-inset-4fd7774f)")]
    [:div {:class (cx (css "us-b8feaae0" "us-e99d3d96" "us-095ad1d2" "us-53606eab" "us-18c54492" "us-3b8d60a3") class)
           :style style}
     [:div {:class (css "us-095ad1d2" "us-c028f38c")}
      [owl]
      (into [:div {:class (css "us-48e9448f" "us-568eba7c" "us-dacc5e2f" "us-e0741135" "us-4bff2973")
                   :style {:background-color bg}}]
            (concat children
                    [[:div {:class (css "us-29a0b051" "us-0373435a" "us-6c8e1a6d" "us-01934d71" "us-cfe6e951" "us-f55987f7")
                            :style {:border-color (str "transparent " bg " transparent transparent")}}]]))]]))
