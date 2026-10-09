(ns page.search.views
  "Searching in a doc: the places with the words typed are lit in the page (the
  one the search stands at brighter, and in view), and the popup lists them.
  The lighting is the browser's text highlights (CSS.highlights) over ranges of
  the page's text, so the text itself is not touched. Original:
  page.search.plugin and page.search.state."
  (:require [board.text.layout :as layout]
            [editor.selection.range :as range]
            [page.search.state :as state]
            [page.state :as page]
            [red.react :as react]
            [search.state.combined-menu :as menu]
            [uni.flow :as flow :refer [<sub]]))

(defn- rects-of
  "[{:left :top :width :height} …] of the client rects of `range`, in the coordinates
  of the element `base`, rounded."
  [^js base ^js range]
  (let [b (.getBoundingClientRect base)]
    (mapv (fn [^js r] {:left (js/Math.round (- (.-left r) (.-left b))) :top (js/Math.round (- (.-top r) (.-top b)))
                       :width (js/Math.round (.-width r)) :height (js/Math.round (.-height r))})
          (array-seq (.getClientRects range)))))

(defn- layer*
  "Lights the matches of the search in doc `doc-id`: a wash over each place on
  the page, the one the search stands at brighter and in view. Over the
  element `interactive-ref`, which it is placed in."
  [doc-id ^js interactive-ref]
  (let [open? (<sub ::menu/open?)
        scope (<sub ::menu/scope-id)
        text (<sub ::menu/search-text)
        current (<sub ::state/current)
        expanded (<sub ::state/expanded)
        on? (and open? (= scope doc-id) (seq text))
        matches (when on? (<sub ::state/matches doc-id text))
        _ (<sub :page.state/doc doc-id)
        [lit set-lit!] (react/use-state [])]
    ;; After every render: where the matches are on the page now.
    (react/use-effect
     (fn []
       (let [now (if-let [base (and on? (.-current interactive-ref))]
                   (vec (keep-indexed
                         (fn [i {:keys [block-id start end]}]
                           (when-let [range (range/dom-range block-id start end)]
                             {:i i :rects (rects-of base range)}))
                         matches))
                   [])]
         (when (not= now lit) (set-lit! now)))
       js/undefined)
     js/undefined)
    ;; The match the search stands at comes into view.
    (react/use-effect
     (fn []
       (when-let [{:keys [block-id]} (and on? (nth matches (mod current (max 1 (count matches))) nil))]
         (let [t (js/setTimeout
                  #(when-let [el (range/block-element block-id)]
                     (.scrollIntoView el #js {:block "center" :behavior "instant"}))
                  50)]
           #(js/clearTimeout t))))
     #js [(str on?) (str current) (str text) (str (count expanded))])
    (when (seq lit)
      [:div {:data-wc "doc-find" :aria-hidden true
             :style {:position :absolute :inset 0 :pointer-events :none :z-index 2 :overflow :hidden}}
       (for [{:keys [i rects]} lit
             :let [now? (= i (mod current (max 1 (count matches))))]
             [j {:keys [left top width height]}] (map-indexed vector rects)]
         ^{:key (str i "-" j)}
         [:div {:data-wc (if now? "doc-find-current" "doc-find-match")
                :style {:position :absolute :left left :top top :width width :height height :border-radius "2px"
                        :background (if now? "oklch(72% 0.17 60 / 55%)" "oklch(86% 0.16 95 / 45%)")}}])])))

(defn layer [doc-id interactive-ref] [:f> layer* doc-id interactive-ref])

(defn- excerpt
  "The text of block `block` around the match at `start`: [before match after]."
  [text start end]
  (let [from (max 0 (- start 24))
        to (min (count text) (+ end 40))]
    [(str (when (pos? from) "…") (subs text from start)) (subs text start end) (str (subs text end to) (when (< to (count text)) "…"))]))

(defn results
  "The popup's rows for the matches of `text` in doc `doc`."
  [text doc]
  (let [doc-id (:item-id doc)
        found (<sub ::state/matches doc-id text)
        current (<sub ::state/current)
        o (page/editable @flow/app-db doc-id)]
    [:div {:data-wc "doc-search-results" :style {:overflow-y :auto :max-height "60vh" :padding "8px 0"}}
     (if (empty? found)
       [:div {:style {:padding "6px 14px" :font-size "12px" :font-weight 700 :letter-spacing ".75px" :text-transform :uppercase
                      :color "var(--us-fg-subtlest-elevated-4d4e54ae)"}} "No results"]
       [:<>
        [:div {:style {:padding "2px 14px 6px" :font-size "12px" :color "var(--us-fg-subtlest-elevated-4d4e54ae)"}}
         (str (inc (mod current (count found))) " of " (count found) (when (>= (count found) 500) "+"))]
        (for [[i {:keys [block-id start end]}] (map-indexed vector found)
              :let [block-text (layout/block-text (get-in o [:data :content block-id]))
                    [before hit after] (excerpt block-text start end)]]
          ^{:key i}
          [:button {:type :button :data-wc "doc-search-result" :aria-current (= i (mod current (count found)))
                    :on-click #(flow/dispatch ::state/set-current doc-id text i)
                    :style {:display :block :width "100%" :text-align :left :padding "6px 14px" :border 0 :background
                            (if (= i (mod current (count found))) "var(--us-bg-menu-item-elevated-selected-e8a4ffc0)" :none)
                            :cursor :pointer :font-size "14px" :color :inherit :white-space :nowrap :overflow :hidden
                            :text-overflow :ellipsis :font-family "Dinsical,system-ui,sans-serif"}}
           before [:mark {:style {:background "oklch(86% 0.16 95 / 55%)" :color :inherit}} hit] after])])]))
