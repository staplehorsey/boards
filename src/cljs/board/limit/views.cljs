(ns board.limit.views
  "The board size warning, in the corner of a board with more than 9500 items.
  Original: Q0h and P0h (main.js:342811-342884)."
  (:require [board.limit.state :as state]
            [common.icon :refer [icon]]
            [common.link :refer [link]]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn compact-count
  "1000 as 1k, 12400 as 12.4k, below that the number. Original: JEa."
  [n]
  (cond (or (nil? n) (zero? n)) "0"
        (zero? (mod n 1000)) (str (quot n 1000) "k")
        (> n 1000) (str (/ (js/Math.round (/ n 100)) 10) "k")
        :else (str n)))

(defn- callout
  "Original: P0h."
  [file-id total]
  [:div {:class (cx (css :position :absolute) (css :border-radius "8px") (css :padding "10px") (css :display :flex)
                        (css :flex-wrap :wrap) (css :font-size "13px") (css :max-width "262px")
                        (css :background-color "#293845") (css :color "#fff"))
         :style {:bottom 20 :left 84}
         :data-wc "board-limit-callout"}
   [:div {:class (cx (css :text-transform :uppercase) (css :font-size "11px") (css :font-weight 700)
                     (css :line-height "11px") (css :display :flex) (css :align-items :center) (css :width "100%")
                     (css :margin-bottom "10px"))}
    [icon {:icon :alert-triangle-20 :color "oklch(82% 0.120965 70)" :class (css :margin-right "10px")}]
    "Board size warning"
    [:button {:type :button :aria-label "Close" :class (cx (css :margin-left :auto) (css :cursor :pointer))
              :on-click #(flow/dispatch ::state/dismiss-callout file-id)}
     [icon {:icon :close-20 :color "#FFFFFF"}]]]
   [:div {:class (cx (css :font-weight 500) (css :margin-bottom "4px"))}
    "Total objects: " (compact-count total)]
   [:div {:class (cx (css :padding "10px") (css :border-radius "3px") (css :font-weight 400)
                     (css :line-height "16px") (css :background-color "#efa54494"))}
    (str "Your board might slow down with more than " (compact-count 10000) " objects.")
    [link {:href "https://legacy.invalid/learn/boards/performance" :target "_blank"
           :class (cx (css :color "#fff") (css :margin-left "5px") (css :text-decoration-line :underline)
                      (css :text-decoration-thickness "2px") (css :text-decoration-color "#edf1f54d")
                      (css :text-underline-offset "2px"))}
     "Learn more"]]])

(defn limit-callout
  "Shown while the board of `file-id` is large and the warning isn't dismissed. Original: Q0h."
  [file-id]
  (when (<sub ::state/show-limit-callout? file-id)
    [callout file-id (<sub ::state/item-count file-id)]))
