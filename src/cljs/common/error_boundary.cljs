(ns common.error-boundary
  "Catches the render errors of its children and shows the technical issue
  notice in their place, logging \"<context> render error: <message>\".
  Original: $W.gSm (main.js:450370; {:context :on-error :class :style}), whose
  fallback is the technical issue banner (bqd)."
  (:require [common.banner :as banner]
            [reagent.core :as r]
            [uni.core :refer [css]]))

(def ^:private boundary
  (r/create-class
   {:display-name "error-boundary"
    :get-initial-state (fn [] #js {:renderError nil})
    :get-derived-state-from-error (fn [e] #js {:renderError e})
    :component-did-catch (fn [^js this e info]
                           (let [{:keys [context on-error]} (second (.. this -props -argv))]
                             (if on-error
                               (on-error e info)
                               (js/console.error (str (or context "App") " render error: " (some-> e .-message)) e info))))
    :render (fn [^js this]
              (let [[_ {:keys [class style]} & children] (.. this -props -argv)]
                (if (.. this -state -renderError)
                  [:div {:class (or class (css "us-4286499f" "us-095ad1d2" "us-53606eab" "us-18c54492")) :style style}
                   [banner/callout {} "Sorry, there's a technical issue. " [:br] "Please try "
                    [banner/text-link {:href "#" :on-click (fn [^js e] (.preventDefault e) (.reload js/location))}
                     "reloading the app"]
                    "."]]
                  (into [:<>] children))))}))

(defn error-boundary
  "[error-boundary {:context :item} & children]"
  [props & children]
  (into [boundary props] children))
