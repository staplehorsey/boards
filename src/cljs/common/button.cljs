(ns common.button
  "Plain buttons and the expand/collapse triangle.
  Original: mX (main.js:456338), $W.gCe/aCe (main.js:247681-247688)."
  (:require [common.elevated :as elevated]
            [common.tooltip :refer [tooltip]]
            [reagent.core :as r]
            [uni.core :refer [css cx]]))

(defn button
  "[button {:disabled? …} & children] — a type=button <button>."
  [{:keys [disabled?] :as props} & children]
  (into [:button (r/merge-props {:type :button :disabled disabled?} (dissoc props :disabled?))] children))

(defn- triangle [{:keys [elevated? disabled? expanded? empty? color]}]
  [:svg {:class (css :transition "transform .1s,color .1s" :display :block "us-04e7bc51")
         :width 5 :height 9 :fill "currentColor"
         :style {:color color :transform (when (and expanded? (not disabled?)) "rotate(90deg)")}}
   (if empty?
     [:circle {:class (if elevated? (css :color (v :fg-subtlest-elevated) "us-213a2c0f") (css :color (v :fg-subtlest) "us-dadc9a13"))
               :cx "50%" :cy "50%" :r 2.5 :fill "currentColor"}]
     [:path {:d "M4.7962 4.9004C5.0679 4.6892 5.0679 4.3108 4.7962 4.0996L0.97649 1.13032C0.59428 0.83321 0 1.07691 0 1.53075V7.4693C0 7.9231 0.59428 8.1668 0.97649 7.8697L4.7962 4.9004Z"}])])

(defn- expand-button* [{:keys [disabled? hover-bg-color tooltip-text empty? color expanded? tooltip-alignment
                               shortcut on-click size style aria class tooltip-delay]
                        :or {disabled? false empty? false color :currentColor expanded? false
                             tooltip-alignment :top size 16 tooltip-delay :short}}]
  (let [elevated? (elevated/elevated?)]
    [tooltip {:alignment tooltip-alignment :delay tooltip-delay :distance 4 :tooltip tooltip-text :shortcut shortcut}
     [button (merge {:disabled? (or disabled? empty?)
                     :class (cx (css :border-radius "3px" :flex-shrink 0 :justify-content :center :align-items :center :display :flex
                                     "&:not(:disabled):hover" {:background-color "var(--fancy-expand-hover-bg-color)"} "us-c78ea48c")
                                (if disabled? (css :cursor :default "us-043c1853") (css :cursor :pointer "us-29ef099b"))
                                (if elevated?
                                  (css :--fancy-expand-hover-bg-color (v :bg-navbar-indicator-elevated))
                                  (css :--fancy-expand-hover-bg-color (v :bg-navbar-indicator)))
                                class)
                     :style (merge {:height size :width size}
                                   (when hover-bg-color {"--fancy-expand-hover-bg-color" hover-bg-color})
                                   style)
                     :on-mouse-down #(.preventDefault %)
                     :on-click on-click
                     :aria-expanded expanded?}
                    (into {} (map (fn [[k v]] [(keyword (str "aria-" (name k))) v])) aria))
      [triangle {:elevated? elevated? :disabled? disabled? :expanded? expanded? :empty? empty? :color color}]]]))

(defn expand-button
  "The triangle that expands/collapses a tree row. `:tooltip` is renamed to
  avoid clashing with the tooltip component."
  [props]
  [:f> expand-button* (-> props (assoc :tooltip-text (:tooltip props)) (dissoc :tooltip))])
