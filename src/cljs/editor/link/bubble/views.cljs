(ns editor.link.bubble.views
  "The link bubble: a dark bar above the caret with the address the link under
  it goes to and a pencil to change it."
  (:require ["react-dom" :as react-dom]
            [common.icon :refer [icon]]
            [editor.link.bubble.state :as state]
            [reagent.core :as r]
            [uni.flow :refer [<sub]]))

(defn- caret-rect
  "The client rect of the caret at `offset` of block `block-id`."
  [block-id offset]
  (when-let [block (js/document.querySelector (str "[data-block-id=\"" block-id "\"]"))]
    (let [walker (js/document.createTreeWalker block js/NodeFilter.SHOW_TEXT)]
      (loop [remaining offset]
        (when-let [^js node (.nextNode walker)]
          (let [len (.-length (.-data node))]
            (if (<= remaining len)
              (let [range (js/document.createRange)]
                (.setStart range node remaining)
                (.setEnd range node remaining)
                (let [rect (.getBoundingClientRect range)]
                  (if (pos? (.-height rect)) rect (.getBoundingClientRect block))))
              (recur (- remaining len)))))))))

(defn bubble
  "The bubble of the link under the caret, if any. `open-link!` is called with the
  selection of the whole link, to open the link menu on it."
  [open-link!]
  (when-let [{:keys [block-id offset href from to]} (<sub ::state/at)]
    (let [place! (fn [^js el]
                   (when el
                     (if-let [^js rect (caret-rect block-id offset)]
                       (let [w (.-offsetWidth el)]
                         (set! (.. el -style -left) (str (max 8 (- (.-left rect) (/ w 2))) "px"))
                         (set! (.. el -style -top) (str (- (.-top rect) 44) "px"))
                         (set! (.. el -style -visibility) "visible"))
                       (set! (.. el -style -visibility) "hidden"))))]
      (react-dom/createPortal
       (r/as-element
        [:div {:data-wc "link-bubble" :ref place! :on-mouse-down #(.preventDefault %)
               :style {:position :fixed :left 0 :top 0 :visibility "hidden" :z-index 600 :height "40px" :box-sizing :border-box
                       :display :flex :align-items :center :gap "10px" :padding "0 10px 0 12px" :border-radius "8px"
                       :background "oklch(0.3 0.03 248)" :color "white" :font-size "14px" :font-weight 500
                       :font-family "Dinsical,system-ui,sans-serif" :box-shadow "0 4px 16px rgba(0,0,0,.3)" :white-space :nowrap}}
         [icon {:icon :globe-abstract-20 :width 20 :height 20}]
         [:span {:style {:max-width "420px" :overflow :hidden :text-overflow :ellipsis}} href]
         [:span {:style {:width "1px" :height "20px" :background "rgba(255,255,255,0.2)"}}]
         [:button {:type :button :aria-label "Edit link" :data-wc "link-bubble-edit"
                   :on-click (fn [_] (open-link! [block-id from] [block-id to]))
                   :style {:border 0 :background :none :color :inherit :cursor :pointer :padding 0 :display :flex}}
          [icon {:icon :pen-outline-20 :width 20 :height 20}]]])
       js/document.body))))
