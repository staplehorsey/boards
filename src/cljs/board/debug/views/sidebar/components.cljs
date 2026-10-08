(ns board.debug.views.sidebar.components
  "The small parts of the debug sidebar's tabs: a titled section, a button, a checkbox, a number box,
  a collapsible data viewer and the short id of an item, which selects it. Plain inline styles on the
  theme's colors, as the sidebar is a developer's tool and has no design of its own.
  Original: board.debug.views.sidebar.components (uuid-preview** with select-item, can-select-item?;
  main.js:496141-496205) and the common parts the tabs use (E6 the data viewer, C6 the button, x5 the
  checkbox, K6 the section)."
  (:require [board.selection.state :as selection]
            [cljs.pprint :as pprint]
            [clojure.string :as str]
            [items.state]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def fg "var(--us-fg-base-3a2db074)")
(def fg-subtle "var(--us-fg-subtle-ec02c4a4)")
(def bg "var(--us-bg-base-4315fdef)")
(def bg-subtle "var(--us-bg-subtle-2de10dc3)")
(def border "var(--us-border-base-1a2a8605)")

(defn section
  "A titled group of controls."
  [title & children]
  (into [:section {:style {:padding "8px 12px" :border-bottom (str "1px solid " border)}}
         [:h3 {:style {:margin "0 0 6px" :font-size "12px" :font-weight 600 :text-transform :uppercase :letter-spacing "0.04em"
                       :color fg-subtle}}
          title]]
        children))

(defn button
  "A small button."
  [{:keys [on-click disabled? title active?]} & label]
  (into [:button {:type :button :on-click on-click :disabled disabled? :title title
                  :style {:margin "0 6px 4px 0" :padding "2px 8px" :font-size "12px" :line-height "18px"
                          :border (str "1px solid " border) :border-radius "4px"
                          :background (if active? bg-subtle bg) :color fg
                          :cursor (if disabled? :default :pointer) :opacity (when disabled? 0.5)}}]
        label))

(defn checkbox
  "A checkbox with its label: `on?`, and `on-change` called with the new value."
  [{:keys [on? on-change title]} & label]
  (into [:label {:title title :style {:display :flex :align-items :center :gap "6px" :padding "2px 0" :cursor :pointer}}
         [:input {:type :checkbox :checked (boolean on?) :on-change #(on-change (.. % -target -checked))}]]
        label))

(defn number-box
  "A number input over the atom `a`."
  [a]
  [:input {:type :number :value (str @a) :style {:width "56px" :margin "0 4px"}
           :on-change (fn [e] (let [n (js/parseInt (.. e -target -value))] (when-not (js/isNaN n) (reset! a n))))}])

(defn- pretty [x]
  (try (str/trimr (with-out-str (pprint/pprint x))) (catch :default _ (pr-str x))))

(defn data-viewer
  "`value` as EDN under a title that opens and closes it (closed when `open?` is false at first)."
  [title value {:keys [open?]}]
  (r/with-let [open (r/atom (boolean open?))]
    [:div {:style {:margin "2px 0"}}
     [:div {:style {:cursor :pointer :user-select :none :color fg-subtle :font-size "12px"} :on-click #(swap! open not)}
      (if @open "▾ " "▸ ") title]
     (when @open
       [:pre {:style {:margin "2px 0 4px" :padding "4px 6px" :max-height "320px" :overflow :auto :font-size "11px" :line-height "14px"
                      :background bg-subtle :border-radius "4px" :white-space :pre-wrap :word-break :break-all}}
        (pretty value)])]))

(defn uuid-preview
  "The id of an item in small type; a click selects it on the board `vk` (when it is one of its objects)."
  [vk id]
  (let [object? (<sub :items.state/item (:file-id vk) id)]
    [:span {:class "board-debug-sidebar-uuid" :title (if object? "Select" (str id))
            :style {:font-family "monospace" :font-size "10px" :color (if object? "var(--us-fg-accent-primary-4d6a2b0e, #7c5cff)" fg-subtle)
                    :cursor (when object? :pointer)}
            :on-click (when object? #(flow/dispatch ::selection/set-selected-object-ids vk #{id}))}
     (str id)]))
