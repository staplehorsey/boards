(ns common.button
  "Plain and styled buttons, and the expand/collapse triangle.
  Original: mX (main.js:456338), $W.TV/Nue/$W.WV/$W.LX (main.js:456355-456470),
  $W.gCe/aCe (main.js:247681-247688)."
  (:require [common.link :as link]
            [common.elevated :as elevated]
            [common.icon :as icon]
            [common.tooltip :refer [tooltip]]
            [reagent.core :as r]
            [uni.core :refer [css cx]]))

(defn button
  "[button {:disabled? …} & children] — a type=button <button>."
  [{:keys [disabled?] :as props} & children]
  (into [:button (r/merge-props {:type :button :disabled disabled?} (dissoc props :disabled?))] children))

(def ^:private size-classes
  {:tiny "us-8ef96408" :xxs "us-fc0ac180" :xs "us-a26e0000" :s "us-a387e0df" :m "us-9994fe72" :l "us-744113bd"
   :xl "us-6461efae"})

(def ^:private default-tints {:primary :purple :flat :neutral :secondary :neutral :borderless :neutral})

;; One composite class per [variant tint elevated? selected?] combination; each
;; bundles colors, hover, focus ring and disabled styles in the original stylesheet.
(def ^:private style-classes
  {[:flat :neutral] "us-4ebff96e"
   [:flat :neutral :elevated] "us-63e3a292"

   [:primary :blue] "us-cdfccf9e"
   [:primary :blue :elevated] "us-0018f140"
   [:primary :green] "us-35297976"
   [:primary :green :elevated] "us-14519753"
   [:primary :pink] "us-b1085fc9"
   [:primary :pink :elevated] "us-949f38ec"
   [:primary :purple] "us-39536268"
   [:primary :purple :elevated] "us-f4724371"
   [:primary :red] "us-6f0e7a99"
   [:primary :red :elevated] "us-31a1301f"
   [:primary :violet] "us-ca6492ce"
   [:primary :violet :elevated] "us-3d6f7add"

   [:secondary :blue] "us-e57d072c"
   [:secondary :blue :elevated] "us-d50b9222"
   [:secondary :green] "us-6a8c4765"
   [:secondary :green :elevated] "us-5c9a15a3"
   [:secondary :neutral] "us-f5d64737"
   [:secondary :neutral :selected] "us-8ec5ea48"
   [:secondary :neutral :elevated] "us-c12b5c7e"
   [:secondary :neutral :elevated :selected] "us-df7bfde4"
   [:secondary :pink] "us-18fcce54"
   [:secondary :pink :elevated] "us-07f380ae"
   [:secondary :purple] "us-ecb58efe"
   [:secondary :purple :elevated] "us-9b981f72"
   [:secondary :red] "us-2b13ce16"
   [:secondary :red :elevated] "us-0a3111a4"
   [:secondary :violet] "us-10f340bc"
   [:secondary :violet :elevated] "us-32aa2cac"

   [:borderless :blue] "us-1cda9fa4"
   [:borderless :blue :selected] "us-fc2dea7b"
   [:borderless :blue :elevated] "us-b7bed849"
   [:borderless :blue :elevated :selected] "us-d587f720"
   [:borderless :green] "us-867e257e"
   [:borderless :green :selected] "us-f634a56b"
   [:borderless :green :elevated] "us-582282a9"
   [:borderless :green :elevated :selected] "us-45121390"
   [:borderless :neutral] "us-21f038dd"
   [:borderless :neutral :elevated] "us-006e5e67"
   [:borderless :pink] "us-ee6825ef"
   [:borderless :pink :selected] "us-56163d1d"
   [:borderless :pink :elevated] "us-598c417c"
   [:borderless :pink :elevated :selected] "us-5dabd91f"
   [:borderless :purple] "us-02fe7171"
   [:borderless :purple :selected] "us-a23b4159"
   [:borderless :purple :elevated] "us-d465dee6"
   [:borderless :purple :elevated :selected] "us-b416420a"
   [:borderless :red] "us-6bf81f6e"
   [:borderless :red :selected] "us-f516e82e"
   [:borderless :red :elevated] "us-9bd6ec89"
   [:borderless :red :elevated :selected] "us-4fdef3fd"
   [:borderless :violet] "us-79363596"
   [:borderless :violet :selected] "us-7e128e93"
   [:borderless :violet :elevated] "us-e2ffb4ef"
   [:borderless :violet :elevated :selected] "us-1058ec88"})

(defn- aria-attrs [aria]
  (into {} (map (fn [[k v]] [(keyword (str "aria-" (name k))) v])) aria))

(defn- styled-button* [{:keys [disabled? selected? variant tint size style aria href route comp*]
                         :or {size :s variant :secondary}
                         :as props}
                       children]
  (let [tint (or tint (get default-tints variant :neutral))
        combo (cond-> [variant tint]
                (elevated/elevated?) (conj :elevated)
                selected? (conj :selected))
        style-class (or (get style-classes combo)
                        (throw (ex-info "Unsupported button style combo" {:combo combo})))
        ;; With :href or :route, a router link. Original: $W.nQ.
        tag (or comp* (if (or href route) link/link :button))]
    (into [tag (r/merge-props (cond-> {:class (cx style-class (get size-classes size)) :style style :disabled disabled?}
                                (= :button tag) (assoc :type :button))
                              (merge (aria-attrs aria)
                                     (dissoc props :aria :selected? :disabled? :style :size :variant :tint :theme
                                             :hover-style :comp*)))]
          children)))

(defn styled-button
  "[styled-button {:variant :primary|:secondary|:flat|:borderless :tint … :size :s …} & children].
  Original: $W.TV."
  [props & children]
  [:f> styled-button* props children])

(defn flat-button
  "Original: Nue."
  [props & children]
  (into [styled-button (merge {:variant :flat} props)] children))

(defn centered
  "Centers its children. Original: UPi and $W.LX (the same component)."
  [& children]
  (into [:div {:class (css :display :flex :justify-content :center :align-items :center)}] children))

(defn button-icon
  "A sprite icon centered in a button. Original: $W.WV."
  ([icon-name] (button-icon icon-name nil))
  ([icon-name props] [centered [icon/icon (merge {:icon icon-name} props)]]))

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
