(ns common.fixed-menu
  "A popup in a fixed layer over the page, placed beside an anchor element.
  Original: Z2 (main.js:455048) with HQi and aUm (454944-455046)."
  (:require ["react-dom" :as react-dom]
            [reagent.core :as r]
            [uni.core :refer [css cx]]))

(def ^:private viewport-margin
  "Original: cUm."
  12)

(defn- place
  "The popup's top left beside `anchor` (a DOMRect): :x-align :left starts at
  the anchor's left, :y-align :bottom with :y-outside? below it, :y-align :top
  with :y-outside? above it. Original: Lq with the defaults bUm."
  [^js anchor {:keys [x-align y-align y-outside? x-distance y-distance] :or {x-align :center x-distance 0 y-distance 0}} width height]
  {:left (case x-align
           :left (+ (.-left anchor) x-distance)
           :right (- (.-right anchor) width x-distance)
           (- (+ (.-left anchor) (/ (.-width anchor) 2)) (/ width 2)))
   :top (+ (if (and (= :top y-align) y-outside?) (- (.-top anchor) height) (.-bottom anchor)) y-distance)})

(defn- layer
  [{:keys [el- align shrink-to-viewport? style class menu-class]} children]
  (r/with-let [menu-el (atom nil)
               size (r/atom nil)
               layer-id (str (gensym "fixed-menu-layer-"))
               measure! (fn []
                          (when-let [el @menu-el]
                            (let [r (.getBoundingClientRect el)
                                  s {:width (.-width r) :height (.-height r)}]
                              (when (not= s @size) (reset! size s)))))]
    (let [anchor (some-> @el- .getBoundingClientRect)
          vw (- js/window.innerWidth (* 2 viewport-margin))
          vh (- js/window.innerHeight (* 2 viewport-margin))
          {:keys [width height] :or {width 0 height 0}} @size
          width (if shrink-to-viewport? (min width vw) width)
          {:keys [left top]} (when anchor (place anchor align width height))
          max-height (when shrink-to-viewport? (max 0 (- (+ viewport-margin vh) (or top 0))))
          height (if max-height (min height max-height) height)
          ;; Kept inside the viewport. Original: CZa.
          left (when left (max viewport-margin (min left (- (+ viewport-margin vw) width))))
          top (when top (max viewport-margin (min top (- (+ viewport-margin vh) height))))]
      (r/after-render measure!)
      [:div {:class (cx (css :height "100%" :left 0 :position :fixed :pointer-events :none :width "100%" :top 0 :z-index 1000)
                        class)}
       (into [:div {:ref #(reset! menu-el %)
                    :class (cx (css :position :absolute :pointer-events :auto)
                               (when shrink-to-viewport?
                                 (cx (css :max-height "var(--fixed-menu-max-height)" :max-width "var(--fixed-menu-max-width)")
                                     [(css "&>*" {:max-height "var(--fixed-menu-max-height)"})
                                      (css "&>*" {:max-width "var(--fixed-menu-max-width)"})]))
                               (when-not @size (css :opacity 0))
                               menu-class)
                    :style (merge {:top top :left left}
                                  style
                                  (when shrink-to-viewport?
                                    {"--fixed-menu-max-height" max-height "--fixed-menu-max-width" vw}))}]
             children)
       [:div {:id layer-id
              :class (css :height 0 :left 0 :pointer-events :none :position :absolute :top 0 :width 0 :z-index 1)}]])))

(defn fixed-menu
  "[fixed-menu {:el- anchor-atom :align {...} :shrink-to-viewport? bool :style
  :class} & children], rendered into document.body. Original: Z2."
  [props & children]
  (react-dom/createPortal (r/as-element [layer props children]) js/document.body))
