(ns editor.ref.plugins.display-as-menu.views
  "The display-as menu: a small dark panel under the mention of an item the
  caret is in, with the ways to show it. Original:
  editor.ref.plugins.display-as-menu.views/display-as-menu."
  (:require ["react-dom" :as react-dom]
            [editor.ref.plugins.display-as-menu.state :as state]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- rect-at
  "The client rect of the character at `offset` of block `block-id`."
  [block-id offset]
  (when-let [block (js/document.querySelector (str "[data-block-id=\"" block-id "\"]"))]
    (let [walker (js/document.createTreeWalker block js/NodeFilter.SHOW_TEXT)]
      (loop [remaining offset]
        (when-let [^js node (.nextNode walker)]
          (let [len (.-length (.-data node))]
            (if (< remaining len)
              (let [range (js/document.createRange)]
                (.setStart range node remaining)
                (.setEnd range node (inc remaining))
                (.getBoundingClientRect range))
              (recur (- remaining len)))))))))

(defn menu
  "The open display-as menu, if any, in a layer over the page."
  []
  (when-let [{:keys [block-id start item-id kind] :as at} (<sub ::state/at)]
    (let [place! (fn [^js el]
                   (when el
                     (if-let [^js rect (rect-at block-id start)]
                       (do (set! (.. el -style -left) (str (.-left rect) "px"))
                           (set! (.. el -style -top) (str (+ (.-bottom rect) 4) "px"))
                           (set! (.. el -style -visibility) "visible"))
                       (set! (.. el -style -visibility) "hidden"))))]
      (react-dom/createPortal
       (r/as-element
        [:div {:data-wc "display-as-menu" :data-item-id (some-> item-id str) :on-mouse-down #(.preventDefault %) :ref place!
               :style {:position :fixed :left 0 :top 0 :visibility "hidden" :z-index 600 :min-width "190px"
                       :background "oklch(0.3 0.03 248)" :color "white" :border-radius "6px" :padding "5px 0"
                       :font-size "13px" :font-weight 500 :font-family "Dinsical,system-ui,sans-serif"
                       :box-shadow "0 4px 16px rgba(0,0,0,.3)"}}
         [:div {:style {:opacity 0.6 :padding "4px 13px" :font-size "11px" :text-transform :uppercase}} (if (= :link kind) "view as…" "display as…")]
         (doall
          (for [[option label] (state/options-of at)]
            ^{:key option}
            [:div {:role "option" :data-kind (name option) :aria-selected (= option (state/current-option at))
                   :on-mouse-down (fn [^js e] (.preventDefault e) (flow/dispatch-sync ::state/choose option))
                   :style {:padding "0 13px" :height "28px" :display :flex :align-items :center :cursor :pointer
                           :margin "0 5px" :border-radius "5px"
                           :background (when (= option (state/current-option at)) "rgb(35,134,222)")}}
             label]))])
       js/document.body))))
