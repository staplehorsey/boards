(ns editor.block-menu.views
  "The block menu: the slash menu's list over the block whose handle opened it,
  with a search field that has the keyboard. What is typed and the item lit
  belong to the open menu alone. Original: the block menu of the page editor."
  (:require [editor.block-menu.state :as state]
            [editor.selection.dom :as selection-dom]
            [editor.slash.views :as slash-views]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- done!
  "Gives the keyboard back to the doc, its caret where the menu left it."
  []
  (js/setTimeout #(when-let [place! (:place-caret! @selection-dom/current)] (place!)) 0))

(def ^:private elsewhere-kinds
  "The kinds whose choice gives the keyboard to something else (a table's cell, an embed's address, the templates, the
  link menu) or opens another item: the doc doesn't take it back."
  #{:table :template :external-link :board :doc :folder :embed})

(defn- chosen!
  "After `kind` was chosen: the doc has the keyboard again, unless the kind took it elsewhere."
  [kind]
  (when-not (elsewhere-kinds kind) (done!)))

(defn- search-field [vk query selected]
  (let [choose! (fn [kind] (flow/dispatch-sync ::state/choose vk kind) (chosen! kind))
        close! (fn [] (flow/dispatch-sync ::state/cancel vk) (done!))
        slash? (:slash? (<sub ::state/open))
        move! (fn [delta]
                (let [n (count (state/matches @query))]
                  (when (pos? n) (swap! selected #(mod (+ % delta) n)))))]
    [:input {:type :text :value @query :auto-focus true :placeholder "Search blocks" :aria-label "Search blocks"
             :data-wc "block-menu-search"
             :on-change #(do (reset! query (.. % -target -value)) (reset! selected 0))
             :on-key-down (fn [^js e]
                            (case (.-key e)
                              "ArrowDown" (do (.preventDefault e) (move! 1))
                              "ArrowUp" (do (.preventDefault e) (move! -1))
                              "Enter" (do (.preventDefault e) (choose! (first (nth (state/matches @query) @selected nil))))
                              "Escape" (do (.preventDefault e) (close!))
                              ;; (A slash menu goes with the slash.)
                              "Backspace" (when (and slash? (empty? @query))
                                            (.preventDefault e)
                                            (flow/dispatch-sync ::state/erase)
                                            (done!))
                              nil))
             :style {:width "100%" :box-sizing :border-box :border 0 :outline 0 :background :none :color "white"
                     :font "inherit" :padding 0 :line-height "15px" :height "15px"}}]))

(defn- panel [vk block-id]
  (let [query (r/atom "") selected (r/atom 0)]
    (fn [vk block-id]
      (when-let [r (some-> (js/document.querySelector (str "[data-block-id=\"" block-id "\"]")) .getBoundingClientRect)]
        [:<>
         [:div {:data-wc "block-menu-backdrop" :on-mouse-down #(do (flow/dispatch ::state/close) (done!))
                :style {:position :fixed :inset 0 :z-index 499}}]
         [slash-views/panel {:header [search-field vk query selected] :options (state/matches @query) :selected @selected
                             :on-choose #(do (flow/dispatch-sync ::state/choose vk %) (chosen! %))
                             :style {:position :fixed :left (- (.-x r) 6) :top (- (.-top r) 5)}}]]))))

(defn menu
  "The open block menu, if any, for the page viewport key `vk`."
  [vk]
  (when-let [{:keys [block-id]} (<sub ::state/open)]
    ^{:key (str block-id)} [panel vk block-id]))
