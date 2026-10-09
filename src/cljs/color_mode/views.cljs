(ns color-mode.views
  "Puts the color mode in effect on <html>, so every surface's theme tokens
  (--us-bg-*, --us-fg-*, …) follow it. Original: ine (main.js:243301) with
  U7b (the mode → theme class map), twb/wwb (set-theme!) and the whicme cookie."
  (:require [color-mode.state :as color-mode]
            [goog.net.Cookies]
            [red.react :as react]
            [uni.flow :as flow]))

(def theme-classes
  "The stylesheet's theme class for each color mode. Original: U7b."
  {:light "us-theme-light-84dc03b4" :dark "us-theme-dark-eddd5437" :whimsy "us-theme-whimsy-9711fd03"})

(defn set-theme!
  "Replaces <html>'s us-theme-* class with `cls`. Original: twb's set-theme!."
  [cls]
  (let [cl (.-classList js/document.documentElement)]
    (doseq [c (vec (array-seq (.from js/Array cl)))]
      (when (.startsWith c "us-theme-") (.remove cl c)))
    (when cls (.add cl cls))))

(def ^:private cookie-max-age "Original: 3456E4 seconds." 34560000)

(defn- theme-root* []
  (let [mode (flow/<sub ::color-mode/effective-color-mode)]
    (react/use-effect
     (fn []
       (set-theme! (theme-classes mode))
       ;; Native controls (checkboxes, selects, date inputs) match the mode too.
       (set! (.. js/document -documentElement -style -colorScheme) (if (= :dark mode) "dark" "light"))
       ;; The effective light/dark mode, for pages served before the app runs.
       (.set (goog.net.Cookies/getInstance) "whicme" (if (= :dark mode) "dark" "light")
             #js {:maxAge cookie-max-age :path "/" :sameSite "lax"})
       js/undefined)
     #js [(name mode)])
    nil))

(defn theme-root
  "Renders nothing; keeps <html>'s theme class on the effective color mode."
  []
  [:f> theme-root*])
