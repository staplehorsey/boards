(ns page.switch
  "The on/off switch of the doc's menus (the comments menu and focus mode's
  options). Original: $W.fW with :tint :green (main.js:353720 …)."
  (:require [uni.core :refer [cx]]))

(defn switch
  "A switch, lit when `on?`. With :span? it is drawn as a span (focus mode's
  options, whose whole row is the button), else as a button of its own."
  [{:keys [on? on-click span? class]}]
  (let [cls (cx "us-22e00d6b us-9d025e6c"
                (if on?
                  (if span? "us-093c43a6 us-142dd59f" "us-093c43a6 us-c45d9500 us-142dd59f")
                  "us-97631ce6 us-6fd775a6 us-ee60a1b2")
                (when-not span? "us-089367ae")
                class)
        thumb [:span {:aria-hidden true :class (cx "us-8cc3897d us-d1f477cf" (when on? "us-add46f1e"))}]]
    (if span?
      [:span {:aria-hidden true :class cls} thumb]
      [:button {:type "button" :role "switch" :aria-checked (when on? true) :class cls :on-click on-click} thumb])))
