(ns editor.ref.plugins.search-menu.views
  "The search menu's list: a dark panel under the @ that opened it, its
  rows grouped (people and teams, files, emojis). Original:
  editor.ref.plugins.search-menu.views."
  (:require ["react-dom" :as react-dom]
            [common.icon :refer [icon]]
            [editor.ref.plugins.search-menu.state :as state]
            [editor.selection.dom :as selection-dom]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private panel-class
  "us-1dc007c5 us-5bf337e9 us-702cc24b us-095ad1d2 us-4c8942f4 us-4bff2973 us-969368ba us-2f55575a us-191f868b us-9529cd00 us-1f455b90 us-cb974c54 us-d8f366f8")

(defn- rect-at
  "The client rect of the character at `offset` of block `block-id`."
  [block-id offset]
  (when-let [block (js/document.querySelector (str "[data-block-id=\"" block-id "\"]"))]
    (let [walker (js/document.createTreeWalker block js/NodeFilter.SHOW_TEXT)]
      (loop [remaining offset]
        (when-let [^js node (.nextNode walker)]
          (let [len (.-length (.-data node))]
            (if (< remaining len)
              (let [r (js/document.createRange)]
                (.setStart r node remaining)
                (.setEnd r node (inc remaining))
                (.getBoundingClientRect r))
              (recur (- remaining len)))))))))

(def ^:private group-titles {:people "People" :files "Files"})

(defn- row [i {:keys [title subtitle icon-name native group]} selected? on-choose]
  [:div {:role "option" :aria-selected selected? :data-group (name group)
         :on-mouse-down (fn [^js e] (.preventDefault e) (on-choose i))
         :style {:display :flex :align-items :center :gap "10px" :height "31px" :padding "0 8px" :margin "0 5px"
                 :border-radius "5px" :cursor :pointer :color "white"
                 :background (when selected? "rgb(35,134,222)")}}
   (if native
     [:span {:style {:width "20px" :text-align :center}} native]
     (when icon-name [icon {:icon icon-name}]))
   [:span {:style {:flex 1 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}} title]
   (when subtitle [:span {:style {:opacity 0.6 :font-size "12px"}} subtitle])])

(defn menu
  "The open search menu, if any, in a layer over the page."
  []
  (when-let [{:keys [block-id start selected]} (<sub ::state/open)]
    (let [results (<sub ::state/results)
          ;; Placed once the text is in the DOM: under the trigger.
          place! (fn [^js el]
                   (when el
                     (if-let [^js r (rect-at block-id start)]
                       (do (set! (.. el -style -left) (str (.-left r) "px"))
                           (set! (.. el -style -top) (str (+ (.-bottom r) 2) "px"))
                           (set! (.. el -style -visibility) "visible"))
                       (set! (.. el -style -visibility) "hidden"))))]
      (do
        (react-dom/createPortal
         (r/as-element
          [:div {:data-wc "search-menu" :on-mouse-down #(.preventDefault %) :ref place!
                 :style {:position :fixed :left 0 :top 0 :visibility "hidden" :z-index 600}}
           [:div {:class panel-class
                  :style {:min-width "350px" :min-height "38px" :max-height "400px" :overflow-y :auto :padding "5px 0"
                          :font-size "13px" :font-weight 500 :font-family "Dinsical,system-ui,sans-serif"}}
            (doall
             (for [[i {:keys [group] :as item}] (map-indexed vector results)]
               ^{:key i}
               [:<>
                (when (not= group (:group (nth results (dec i) nil)))
                  [:div {:style {:padding "6px 13px 2px" :font-size "11px" :opacity 0.6 :color "white"}} (group-titles group)])
                [row i (assoc item :icon-name (:icon item)) (= i selected) (fn [i]
                                                                                           (flow/dispatch-sync ::state/choose i)
                                                                                           (some-> @selection-dom/current :place-caret! (apply [])))]]))]])
         js/document.body)))))
