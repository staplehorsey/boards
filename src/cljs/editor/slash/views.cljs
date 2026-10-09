(ns editor.slash.views
  "The slash menu of a doc: a dark list under the block it was opened in.
  Original: the page editor's block menu."
  (:require [common.icon :refer [icon]]
            [editor.slash.state :as state]
            [uni.flow :as flow :refer [<sub]]))

(defn panel
  "The list of block types: a search line (`query`, or the `header` element
  that takes its place) and the `options` ([id title icon shortcut]), the one
  at index `selected` lit; `on-choose` gets the id of the one clicked."
  [{:keys [query header options selected on-choose style]}]
  [:div {:data-wc "slash-menu" :on-mouse-down #(.preventDefault %)
         :style (merge {:width "215px" :z-index 500
                        :background "oklch(0.33 0.029558 248)" :border-radius "8px" :overflow :hidden
                        :box-shadow "0 8px 24px rgba(0,0,0,0.3)" :font-size "13px" :color "white"
                        :font-family "Dinsical,system-ui,sans-serif" :font-weight 500}
                       style)}
   [:div {:style {:background "oklch(0.2 0.02 248)" :padding "11px 14px" :color "oklch(0.7 0.02 248)"}}
    (or header (if (seq query) query "Search blocks"))]
   [:div {:style {:padding "5px" :max-height "420px" :overflow-y :auto}}
    (if (empty? options)
      [:div {:style {:padding "8px" :opacity 0.6}} "No results"]
      (for [[i [id title ic shortcut group]] (map-indexed vector options)
            :let [prev-group (nth (nth options (dec i) nil) 4 nil)]]
        ^{:key id}
        [:<>
         ;; A rule between the groups of the menu.
         (when (and (pos? i) (some? group) (not= group prev-group))
           [:div {:role "separator" :style {:height "1px" :margin "4px 0" :background "rgba(255,255,255,0.1)"}}])
         [:div {:role "menuitem" :data-kind (name id)
                :on-click (fn [_] (on-choose id))
                :style {:display :flex :align-items :center :gap "10px" :height "31px" :padding "0 8px"
                        :border-radius "5px" :cursor :pointer
                        :background (when (= i selected) "rgb(35,134,222)")}}
          [icon {:icon ic}]
          [:span {:style {:flex 1}} title]
          (for [[j k] (map-indexed vector shortcut)]
            ^{:key j} [:kbd {:style {:background "oklab(59.5975% -.00547093 -.0111042 / .5)" :border-radius "3px" :padding "0 5px"
                                     :font-size "11px" :margin-left "4px"}} k])]]))]])

(defn menu
  "The menu, if open, for the page viewport key `vk`."
  [vk]
  (when-let [{:keys [block-id selected] :as open} (<sub ::state/open)]
    (let [el (js/document.querySelector (str "[data-block-id=\"" block-id "\"]"))
          r (some-> el .getBoundingClientRect)
          query (state/query-of @flow/app-db open)
          options (state/matches query)]
      (when r
        [panel {:query query :options options :selected selected
                :on-choose #(flow/dispatch-sync ::state/choose vk %)
                :style {:position :fixed :left (- (.-x r) 6) :top (+ (.-bottom r) -5)}}]))))
