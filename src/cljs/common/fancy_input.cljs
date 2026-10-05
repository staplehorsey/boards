(ns common.fancy-input
  "A styled text input. Original: $W.mT with URd and QRd (main.js:228993-229040,
  454771). Leading and trailing icons (RRd, MRd, NRd) aren't ported."
  (:require [common.elevated :as elevated]
            [uni.core :refer [css cx]]))

(def ^:private size-classes
  "Original: $Rd."
  {:xs "us-3a9c43ff" :s "us-3b44b172" :m "us-7762c8e9" :l "us-567a1e9c" :xl "us-9ace53bd"})

(def ^:private style-classes
  "By [variant elevated? error?]. Original: ORd."
  {[:inset :elevated :error] "us-eccd8497" [:inset :error] "us-18c73604" [:default :error] "us-5b21151d"
   [:default :elevated] "us-387c39ff" [:default] "us-14c5d324" [:inset] "us-68860551"
   [:default :elevated :error] "us-b0dc423f" [:search] "us-f912bb96" [:search :error] "us-90738fe1"
   [:search :elevated] "us-e51e4172" [:inset :elevated] "us-a271d76a" [:search :elevated :error] "us-b2890369"})

(defn- style-class
  "Original: QRd."
  [variant elevated? error?]
  (get style-classes (cond-> [(if (#{:search :inset} variant) variant :default)]
                       elevated? (conj :elevated)
                       error? (conj :error))))

(def ^:private own-keys
  "Original: aSd."
  [:style :container-class :container-style :size :icon :leading-icon :trailing-icon :error? :variant])

(defn- input
  "Original: URd."
  [{:keys [aria auto-focus? disabled? read-only? class] :as props}]
  [:input (merge {:disabled disabled? :read-only read-only? :auto-focus auto-focus?}
                 aria
                 (dissoc props :auto-focus? :disabled? :aria :read-only? :class)
                 {:class (cx (css :appearance :none :outline-style :none "us-bfb801ec") class)})])

(defn- fancy-input* [{:keys [container-style error? container-class variant size style class disabled? read-only?]
                      :or {size :s}
                      :as props}]
  (let [elevated? (elevated/elevated?)
        search? (= :search variant)]
    [:div {:class (cx (css :width "100%" :position :relative "us-8a0c13ce")
                      (if elevated?
                        (css :color (v :fg-subtler-elevated) "us-4becb36e")
                        (css :color (v :fg-subtler) "us-110cadd5"))
                      (when (or disabled? read-only?) (css :opacity ".6" "us-e0f14bde"))
                      container-class)
           :style container-style}
     [input (merge (apply dissoc props own-keys)
                   {:data-fancy-input true
                    :style style
                    :class (cx (css :width "100%" "&::placeholder" {:color "var(--fancy-input-placeholder-color)"}
                                    "us-37610ffd")
                               (if search?
                                 (css :height "44px" :padding-block "8px" :padding-inline "12px"
                                      :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500
                                      :line-height 1 "us-0f159064")
                                 (get size-classes size))
                               (if elevated?
                                 (css :color (v :fg-base-elevated)
                                      :--fancy-input-placeholder-color (v :fg-input-placeholder-elevated) "us-085988c6")
                                 (css :color (v :fg-base) :--fancy-input-placeholder-color (v :fg-input-placeholder)
                                      "us-5775c80e"))
                               (style-class variant elevated? error?)
                               class)})]]))

(defn fancy-input
  "[fancy-input {:variant :search|:inset|:default :size :error? :class
  :container-class ...input attributes}]"
  [props]
  [:f> fancy-input* props])
