(ns page.outline.views
  "The doc's outline: a strip of marks at the left edge, one for the title and
  each heading, the one the reader is at lit; hovering it opens the list of
  their names, and clicking a name takes the caret there. Original:
  page.outline.plugin (dXf with aXf, $Wf, XWf and YWf; main.js:283321-283432)."
  (:require [board.text.layout :as layout]
            [page.outline.state :as state]
            [red.react :as react]
            [uni.core :refer [cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private bar-widths
  "The mark of each kind of heading, as [width indent]. Original: XWf."
  {:title [3 0] :h1 [3 0] :h2 [3 8] :h3 [3 16]})

(defn- bar
  "The mark of a heading. Original: XWf."
  [tag expanded? highlighted? clicked?]
  (let [[w indent] (bar-widths tag)
        w (cond expanded? 14 highlighted? 8 :else w)]
    [:div {:class "us-c028f38c us-095ad1d2 us-4c8942f4 us-44a0e978 us-53606eab us-97098198"
           :style {:width (+ 14 indent)}}
     [:div {:class (cx (cond clicked? "us-573b576f" highlighted? "us-93084534" expanded? "us-1c79b7b7" :else "us-100b051a")
                       "us-65cc9983 us-4bff2973 us-2381c0be us-3de53197")
            :style {:margin-left (if expanded? indent 0) :width w}}]]))

(defn- label
  "The name of a heading in the list. Original: YWf."
  [tag expanded? highlighted? clicked? text]
  [:span {:class (cx (cond clicked? "us-d3a70313" highlighted? "us-093bf136" :else "us-1c24e0d2")
                     "us-24ea800e us-3820f950 us-6fc25d84"
                     (if expanded? "us-31dca1a2" "us-ef238612")
                     (when (#{:title :h1} tag) "us-3cab86ec"))
          :style {:overflow "hidden" :text-overflow "ellipsis" :white-space "nowrap" :padding-right 10}}
   text])

(defn- scroller [^js root]
  (some-> root .-parentElement (.querySelector "[data-wc=page-viewport]")))

(defn- heading-el [^js scroll id]
  (some-> scroll (.querySelector (str "[data-block-id=\"" id "\"]"))))

(defn- go-to!
  "Scrolls to heading `id` and puts the caret at its start. Original: EWf
  (scroll-to-block)."
  [^js root id]
  (when-let [^js sc (scroller root)]
    (when-let [^js el (heading-el sc id)]
      (.scrollTo sc #js {:top (max 0 (- (+ (.-scrollTop sc) (- (.-top (.getBoundingClientRect el)) (.-top (.getBoundingClientRect sc)))) 40))
                         :behavior "smooth"})
      (let [content (.closest el "[contenteditable=true]")
            walker (js/document.createTreeWalker el js/NodeFilter.SHOW_TEXT)
            node (.nextNode walker)]
        (when (and content node)
          (.focus content #js {:preventScroll true})
          (let [r (js/document.createRange)]
            (.setStart r node 0)
            (.collapse r true)
            (doto (js/window.getSelection) .removeAllRanges (.addRange r))))))))

(defn- outline* [item-id]
  (let [heads (<sub ::state/outline-blocks item-id)
        [expanded? set-expanded!] (react/use-state false)
        [highlighted set-highlighted!] (react/use-state nil)
        [clicked set-clicked!] (react/use-state nil)
        root (react/use-ref nil)
        ids (mapv (comp str first) heads)
        update! (fn []
                  (when-let [^js sc (scroller (.-current root))]
                    (let [view (.getBoundingClientRect sc)
                          tops (vec (keep (fn [id]
                                            (when-let [^js el (heading-el sc id)]
                                              [id (.-bottom (.getBoundingClientRect el))]))
                                          ids))]
                      (set-highlighted! (state/highlighted-block-id tops (.-top view) (.-bottom view) clicked)))))]
    (react/use-effect
     (fn []
       (let [sc (scroller (.-current root))
             f #(update!)]
         (update!)
         (when sc (.addEventListener sc "scroll" f #js {:passive true}))
         #(when sc (.removeEventListener sc "scroll" f))))
     #js [(apply str ids) (str clicked)])
    ;; (Only once there is a heading besides the title. Original: aXf, (seq (rest outline-blocks)).)
    (when (next heads)
      [:div {:ref #(set! (.-current root) %)
             :data-wc "page-outline"
             :on-mouse-enter #(set-expanded! true)
             :on-mouse-leave #(set-expanded! false)
             :class (cx "us-c028f38c us-029b4784 us-92625d8f us-095ad1d2 us-a7b331c0 us-14d2eb58 us-29a0b051 us-f293ca8e us-cec36603"
                        "us-3b0775ff" (when expanded? "us-50013fff"))
             :style {:width (if expanded? 300 28) :max-height "calc(100% - 70px)"}}
       [:div {:class (cx (if expanded? "us-98a4f358" "us-75801d75") "us-095ad1d2 us-4c8942f4 us-53606eab us-4dfb61f0"
                         (if expanded? "" "us-e67896e8"))}
        [:ul {:class "us-e5b45d24 us-2f55575a us-0e160099" :style {:padding "0 0 0 0"}}
         (for [[id {:keys [tag] :as block}] heads
               :let [hl? (= (str id) (str highlighted))
                     clicked? (= (str id) (str clicked))]]
           ^{:key (str id)}
           [:li {:class "us-7c5ecf85 us-5fdb58e1 us-2adab29b"}
            [:a {:class "us-095ad1d2 us-4286499f us-089367ae"
                 :style {:color "inherit" :text-decoration "none"}
                 :data-outline-block (str id)
                 :on-click (fn [^js e]
                             (.preventDefault e)
                             (set-clicked! (str id))
                             (go-to! (.-current root) (str id)))}
             [bar tag expanded? hl? clicked?]
             [label tag expanded? hl? clicked? (layout/block-text block)]]])]]])))

(defn outline
  "The outline of doc `item-id`. Original: dXf."
  [item-id]
  [:f> outline* item-id])
