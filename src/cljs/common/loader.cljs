(ns common.loader
  "The loading indicator: three pulsing diamonds. Original: nRd with hRd, and
  the centered $W.$S (main.js:228716-228760)."
  (:require [common.elevated :as elevated]
            [uni.core :refer [css cx]]))

(defn- diamond
  "Original: hRd."
  [delay size]
  [:svg {:class (css :color "var(--fldr-base-color)" :animation "1s ease-in-out infinite us-ef36906b" "us-8c73a160")
         :fill "currentColor" :height size :width size :view-box "0 0 18 18" :preserve-aspect-ratio :xMidYMid
         :style {:animation-delay delay}}
   [:path {:d "M0,9 L9,0 L18,9 L9,18 z"}]])

(defn- diamonds* [{:keys [active-color dark? base-color size class style] :or {size 12}}]
  (let [elevated? (elevated/elevated?)]
    [:div {:class (cx (css :justify-content :center :align-items :center :width :max-content :display :flex "us-c81d7389")
                      (cond
                        dark? (css :--fldr-base-color "oklch(47% .032202 248)"
                                   :--fldr-active-color "oklch(68% .112508 184)" "us-14e0365b")
                        elevated? (css :--fldr-base-color (v :fg-loader-base-elevated)
                                       :--fldr-active-color (v :fg-loader-active-elevated) "us-7230931e")
                        :else (css :--fldr-base-color (v :fg-loader-base) :--fldr-active-color (v :fg-loader-active)
                                   "us-9adb8d55"))
                      class)
           :style (merge {:grid-gap (js/Math.ceil (/ size 3))}
                         (when base-color {"--fldr-base-color" base-color})
                         (when active-color {"--fldr-active-color" active-color})
                         style)
           :aria-live :polite :role :status :aria-label "Loading…"}
     [diamond "0s" size]
     [diamond "0.33s" size]
     [diamond "0.67s" size]]))

(defn diamonds
  "Original: nRd."
  [props]
  [:f> diamonds* props])

(defn centered
  "The indicator centered in its box. Original: $W.$S."
  [{:keys [size base-color active-color dark? class style]}]
  [diamonds {:active-color active-color :base-color base-color :dark? dark? :size (or size 12)
             :class (cx (css :align-items :center :display :flex :justify-content :center :height "100%" :width "100%")
                        class)
             :style (merge {:padding size} style)}])

(defn covering
  "The indicator over its positioned container. Original: aT."
  [props]
  [centered (update props :class cx (css :position :absolute) (css :top 0) (css :left 0) (css :width "100%")
                    (css :height "100%"))])

(defn page
  "The indicator over the whole window. Original: $W.oRd."
  [{:keys [class style]}]
  [centered {:class (cx (css :position :fixed :top 0 :left 0 :width "100%" :height "100%" :pointer-events :none) class)
             :style style}])
