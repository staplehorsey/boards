(ns common.menu
  "Menu rows, separators and submenus, shared by menus and context menus.
  Original: $W.mQ, vQ, $W.tQ, $W.dY (main.js:222258, 450916-451138)."
  (:require ["react-dom" :as react-dom]
            [board.contextbar.views.controls]
            [common.icon]
            [red.content-size]
            [red.dom :as dom]
            [red.react :as react]
            [reagent.core]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defn menu-item
  "A row of a menu. With :container* :button it is a button (vQ's inner
  row); :submenu? adds the chevron. Given children, they make the row in
  place of the icon, title and shortcut. Original: $W.mQ."
  [{:keys [icon title shortcut on-click class disabled? danger? submenu? container* container-props
           on-mouse-enter on-mouse-leave ref style]}
   & children]
  [(or container* :div)
   (merge container-props
          {:class (cx "us-427a464e"
                      (cond disabled? "us-e2682575 us-2b68105a"
                            danger? "us-5015473d us-4d5f9eae us-492f8a6e us-52002ea7"
                            :else "us-e2e9a420 us-52002ea7")
                      class)
           :role "menuitem"
           :style style
           :on-click (when-not disabled?
                       (fn [^js e]
                         (when submenu? (.stopPropagation e))
                         (when on-click (on-click e))))
           :on-mouse-enter on-mouse-enter
           :on-mouse-leave on-mouse-leave
           :ref ref})
   (when (seq children) (into [:span {:class "us-e56d58ed"}] children))
   (when (and (empty? children) icon) [common.icon/icon {:icon icon :width 38 :height 38
                                 :class (if danger?
                                          (css :flex-shrink 0)
                                          (cx (css :color "var(--us-fg-base-elevated-88b39708)") (css :flex-shrink 0)))}])
   (when (empty? children)
     (into [:div {:class (cx (if icon "us-8a0df3b3" "us-d20f214e") "us-8a5ccbd4 us-687a0a88")}] (if (string? title) [title] title)))
   (when (and (empty? children) shortcut)
     [:div {:class "shortcut us-095ad1d2"} [board.contextbar.views.controls/keys-label shortcut]])
   (when (and (empty? children) submenu?)
     [common.icon/icon {:icon :chevron-right-16 :class "us-29a0b051 us-bf18860b"}])])

(defn menu-separator
  "Original: $W.tQ."
  []
  [:div {:class "us-77b15b5f us-5ae4aaf0 us-017adda1 us-f24a24a4 us-e2682575 us-95c9b31d" :data-menu-separator true}])

(defn- button-item
  "A menu row as a button. Original: vQ."
  [props]
  [:div {:class "us-427a464e us-ee7f8558"}
   [menu-item (assoc props
                     :container* :button
                     :container-props {:type :button}
                     :class (cx (css :width "100%") (css :margin 0) (css :text-align :left) (:class props)))]])

;; The open submenu's close fn, so opening another closes it. Original: kSm.
(defonce ^:private open-submenu (atom nil))

(defn- submenu*
  [{:keys [menu-layer-id menu-style menu-class] :as props} children]
  (let [[open? set-open] (react/use-state false)
        [left set-left] (react/use-state 0)
        [top set-top] (react/use-state 0)
        item-el (react/use-ref nil)
        menu-el (react/use-ref nil)
        timer (react/use-ref nil)
        close-fn (react/use-ref nil)
        layer (when menu-layer-id (js/document.getElementById menu-layer-id))
        window-rect (<sub :red.content-size/window-rect)
        clear-timer! (fn [] (when-let [t (.-current timer)] (js/clearTimeout t) (set! (.-current timer) nil)))
        close! (fn [] (set-open false) (when (= (:close-fn @open-submenu) (.-current close-fn)) (reset! open-submenu nil)))
        _ (set! (.-current close-fn) close!)
        open! (fn []
                (let [{other :close-fn other-el :menu-el} @open-submenu]
                  (when (and other (not= other (.-current close-fn))
                             (not (some-> other-el .-current (.contains (.-current item-el)))))
                    (other)))
                (reset! open-submenu {:close-fn (.-current close-fn) :menu-el menu-el})
                (set-open true))]
    (react/use-effect (fn [] clear-timer!) #js [])
    ;; While open, leaving the row and the submenu closes it after a moment.
    (react/use-effect
     (fn []
       (when open?
         (let [els (remove nil? [(.-current item-el) (.-current menu-el)])
               close-timer (atom nil)
               cancel #(when-let [t @close-timer] (js/clearTimeout t) (reset! close-timer nil))
               leave #(when-not @close-timer (reset! close-timer (js/setTimeout (fn [] (reset! close-timer nil) (close!)) 120)))
               ;; After the row's own click handler has run (closing at once
               ;; unmounts the row before React delivers its click).
               click #(do (cancel) (js/setTimeout close! 0))
               handlers {"mouseenter" cancel "mouseleave" leave "click" click}]
           (doseq [el els [t h] handlers] (.addEventListener el t h))
           (fn []
             (cancel)
             (doseq [el els [t h] handlers] (.removeEventListener el t h))
             (when (= (:close-fn @open-submenu) (.-current close-fn)) (reset! open-submenu nil))))))
     #js [open?])
    ;; Beside the row, flipped or clamped to stay in the window.
    (react/use-layout-effect
     (fn []
       (when open?
         (let [r (dom/bounding-rect (.-current item-el))
               m (dom/bounding-rect (.-current menu-el))
               right-x (- (+ (:x r) (:width r)) 6)
               left-x (+ (- (:x r) (:width m)) 6)
               down-y (- (:y r) 6)
               up-y (+ (- (+ (:y r) (:height r)) (:height m)) 6)
               x (cond (<= (+ right-x (:width m)) (- (+ (:x window-rect) (:width window-rect)) 8)) right-x
                       (>= left-x (+ (:x window-rect) 8)) left-x
                       :else (- (+ (:x window-rect) (:width window-rect)) 8 (:width m)))
               y (cond (< (+ down-y (:height m)) (- (+ (:y window-rect) (:height window-rect)) 8)) down-y
                       (>= up-y (+ (:y window-rect) 8)) up-y
                       :else (+ (:y window-rect) 8))]
           (set-left (if layer x (- x (:x r))))
           (set-top (if layer y (- y (:y r))))))
       nil)
     #js [open?])
    [:div {:class (cx (css :position :relative) (css :width "100%")) :ref #(set! (.-current item-el) %)}
     [button-item (assoc (dissoc props :menu-layer-id :menu-style :menu-class :menu-size)
                         :submenu? true
                         :on-mouse-enter (fn [] (when-not (or open? (.-current timer))
                                                  (set! (.-current timer) (js/setTimeout (fn [] (set! (.-current timer) nil) (open!)) 120))))
                         :on-mouse-leave clear-timer!
                         :on-click (fn [_] (open!)))]
     (when open?
       (let [menu (into [board.contextbar.views.controls/popover
                         {:class (cx (if layer (css :position :fixed) (css :position :absolute))
                                     (css :pointer-events :auto) (css :z-index 1) menu-class)
                          :style (merge {:left left :top top} menu-style)
                          :ref #(set! (.-current menu-el) %)}]
                        children)]
         (if layer (react-dom/createPortal (reagent.core/as-element menu) layer) menu)))]))

(defn submenu
  "A row that opens `children` beside it on hover or click. Original: $W.dY."
  [props & children]
  [:f> submenu* props children])
