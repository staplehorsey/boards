(ns editor.ref.plugins.search-menu.views
  "The search menu's list: a dark panel under the @ that opened it, its
  rows grouped (people and teams, files, emojis). Original:
  editor.ref.plugins.search-menu.views."
  (:require ["react-dom" :as react-dom]
            [common.icon :refer [icon]]
            [common.reactions.state.emoji]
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
         :style (if (= :emoji group)
                  {:display :flex :align-items :center :gap "10px" :height "37px" :padding "0 8px" :flex-shrink 0
                   :border-radius "4px" :cursor :pointer :color "white"
                   ;; (Its parts, not the shorthand: React can't update one over the other.)
                   :border-width "1px" :border-style :solid
                   :border-color (if selected? "oklch(0.5 0.03 248)" "transparent")
                   :background (when selected? "oklch(0.4 0.03 248)")}
                  {:display :flex :align-items :center :gap "10px" :height "31px" :padding "0 8px" :margin "0 5px"
                   :border-radius "5px" :cursor :pointer :color "white"
                   :background (when selected? "rgb(35,134,222)")})}
   (if native
     [:span {:style {:width "20px" :text-align :center}} native]
     (when icon-name [icon {:icon icon-name}]))
   [:span {:style {:flex 1 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}} title]
   (when subtitle [:span {:style {:opacity 0.6 :font-size "12px"}} subtitle])])

(def ^:private skin-hands
  "The hand of each skin tone, to pick the default one by."
  ["✋" "✋🏻" "✋🏼" "✋🏽" "✋🏾" "✋🏿"])

(defn- skin-panel
  "The row of hands under the emoji list: the default skin tone of the emoji."
  []
  (let [tone (<sub :common.reactions.state.emoji/skin-tone)]
    [:div {:data-wc "emoji-skin-tones" :style {:margin-top "4px" :padding "8px" :border-radius "8px" :color "white"
                                              :background "oklch(0.33 0.029558 248)" :box-shadow "0 4px 16px rgba(0,0,0,.3)"}}
     [:div {:style {:display :flex :gap "2px" :padding "4px" :border-radius "6px" :background "oklch(0.3 0.03 248)"}}
      (for [[i hand] (map-indexed vector skin-hands)]
        ^{:key i}
        [:button {:type :button :aria-label (str "Skin tone " (inc i)) :aria-pressed (= (inc i) (or tone 1))
                  :on-mouse-down (fn [^js e] (.preventDefault e) (flow/dispatch :common.reactions.state.emoji/set-skin-tone (when (pos? i) (inc i))))
                  :style {:flex 1 :height "34px" :border 0 :border-radius "4px" :cursor :pointer :font-size "20px"
                          :background (if (= (inc i) (or tone 1)) "oklch(0.45 0.03 248)" "transparent")}}
         hand])]
     [:div {:style {:margin-top "6px" :font-size "12px" :color "oklch(0.85 0.02 248)"}} "Set your default emoji skin tone"]]))

(defn menu
  "The open search menu, if any, in a layer over the page."
  []
  (when-let [{:keys [block-id start selected mode]} (<sub ::state/open)]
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
                  :style (if (= :emoji mode)
                           {:width "300px" :min-height "38px" :max-height "500px" :overflow-y :auto :padding "4px"
                            :font-size "14px" :font-weight 500 :font-family "Dinsical,system-ui,sans-serif"}
                           {:min-width "350px" :min-height "38px" :max-height "400px" :overflow-y :auto :padding "5px 0"
                            :font-size "13px" :font-weight 500 :font-family "Dinsical,system-ui,sans-serif"})}
            (doall
             (for [[i {:keys [group] :as item}] (map-indexed vector results)]
               ^{:key i}
               [:<>
                (when (not= group (:group (nth results (dec i) nil)))
                  [:div {:style {:padding "6px 13px 2px" :font-size "11px" :opacity 0.6 :color "white"}} (group-titles group)])
                [row i (assoc item :icon-name (:icon item)) (= i selected) (fn [i]
                                                                                           (flow/dispatch-sync ::state/choose i)
                                                                                           (some-> @selection-dom/current :place-caret! (apply [])))]]))]
           (when (= :emoji mode) [skin-panel])])
         js/document.body)))))

(defn hint
  "The one-time note under the chip of a person just mentioned: they are not
  notified (only @mentions in comments are). Original: the popup of
  editor.ref.plugins.people-chip (Got it, esc)."
  []
  (when-let [{:keys [block-id start]} (<sub ::state/hint)]
    (let [close! #(flow/dispatch ::state/dismiss-hint)
          place! (fn [^js el]
                   (when el
                     (if-let [^js r (rect-at block-id start)]
                       (do (set! (.. el -style -left) (str (.-left r) "px"))
                           (set! (.. el -style -top) (str (+ (.-bottom r) 8) "px"))
                           (set! (.. el -style -visibility) "visible"))
                       (set! (.. el -style -visibility) "hidden"))))]
      (react-dom/createPortal
       (r/as-element
        [:div {:data-wc "mention-hint" :role "dialog" :aria-label "Mentioned people are not notified" :ref place!
               :on-key-down (fn [^js e] (when (= "Escape" (.-key e)) (close!)))
               :style {:position :fixed :left 0 :top 0 :visibility "hidden" :z-index 600 :width "260px" :padding "12px"
                       :border-radius "8px" :color "white" :background "oklch(33% 0.029558 248)"
                       :box-shadow "0 4px 16px rgba(0,0,0,.3)" :font-size "13px" :font-family "Dinsical,system-ui,sans-serif"}}
         [:div {:style {:margin-bottom "4px" :font-weight 600}} "Mentioned people are not notified"]
         [:div {:style {:margin-bottom "10px" :opacity 0.7}} "Only @mentions in comments send notifications."]
         [:button {:type "button" :on-mouse-down #(.preventDefault %) :on-click close!
                   :style {:padding "4px 12px" :border 0 :border-radius "5px" :cursor :pointer :color "white" :background "rgb(35,134,222)"}}
          "Got it"]])
       js/document.body))))
