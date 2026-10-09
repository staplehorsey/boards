(ns common.backlinks.views
  "The backlinks of a board or doc: the files that mention it, each with the
  text around the mention, and the titlebar's button that shows or hides
  them. On a doc they sit at the end of the page, as the original's do; a
  board has no end, so there the button opens them as a menu under it, which
  closes on a click outside or Escape (the original has no backlinks on
  boards). Original: common.backlinks.views (oai the section, gai its toggle,
  lai the list, R9h/B9h a row and N8h its colors; main.js:319944-320230)."
  (:require [board.contextbar.views.controls :as controls]
            [common.backlinks.state :as state]
            [common.fixed-menu :as fixed-menu]
            [common.icon :refer [icon]]
            [file.model :as file]
            [items.model :as items-model]
            [items.url]
            [items.views.titlebar :as titlebar]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- icon-of [item]
  (case (:item-type item)
    :folder :folder-outline-20
    :multipage :folder-outline-tabbed-20
    (if (= :page (file/file-type item)) :file-doc-outline-2-20 :file-outline-board-20)))

(defn- colors
  "The row's colors on the page, or `elevated?` in a menu. Original: N8h (P8h
  picks the elevated ones inside a menu)."
  [elevated?]
  (if elevated?
    {:title (css :color (v :fg-base-elevated))
     :text (css :color (v :fg-subtle-elevated))
     :heading (css :color (v :fg-subtle-elevated))
     :border (css :border-color (v :border-subtle-elevated) :border-width "1px" :border-style :solid)
     :row (css :background-color (v :bg-inset-elevated) :box-shadow (v :shadow-subtlest-elevated))
     :row-hover (cx [(css "&:hover" {:background-color (v :bg-menu-hover-elevated)})]
                    [(css "&:hover" {:box-shadow (v :shadow-subtler-elevated)})])}
    {:title (css :color (v :fg-base))
     :text (css :color (v :fg-subtle))
     :heading (css :color (v :fg-subtle))
     :border (css :border-color (v :border-subtle) :border-width "1px" :border-style :solid)
     :row (css :background-color (v :bg-inset) :box-shadow (v :shadow-subtlest))
     :row-hover (cx [(css "&:hover" {:background-color (v :bg-menu-hover)})]
                    [(css "&:hover" {:box-shadow (v :shadow-subtler)})])}))

(defn- heading
  "\"N Backlinks\". Original: tdi in fai (the toggle's words)."
  [links k]
  [:div {:class (cx (css :letter-spacing "1.08px" :font-weight 500 :text-transform :uppercase :font-size "14px" :line-height "16px")
                    (css :user-select :none :display :flex :align-items :center :gap "6px")
                    (:heading k))}
   [icon {:icon :backlinks-20}]
   (if (seq links)
     (str (count links) (if (= 1 (count links)) " Backlink" " Backlinks"))
     "Backlinks")])

(defn- rows
  "The files that link here. Original: lai with R9h/B9h rows."
  [links elevated?]
  (let [k (colors elevated?)]
    (if (empty? links)
      [:div {:class (cx (css :font-size "14px" :padding-top "14px") (:text k))} "No files link to this one."]
      [:ol {:class (css :padding-top "14px")}
       (for [{:keys [item excerpts]} links]
         ^{:key (str (:item-id item))}
         [:li {:class (cx (css :user-select :none :margin-bottom "8px") [(css "&:last-of-type" {:margin-bottom 0})])}
          [:a {:href (<sub :items.url/labeled-route item) :data-wc "backlink"
               :class (cx (:row k) (css :display :block :padding-inline "16px" :padding-block "12px" :border-radius "3px")
                          (:border k) (:row-hover k))}
           [:div {:class (css :display :flex :align-items :center :margin-left "-2px")}
            [:div {:class (css :flex-shrink 0 :position :relative :display :flex)}
             [icon {:icon (icon-of item)}]]
            [:div {:class (cx (css :font-weight 500 :font-size "15px" :padding-left "4px" :margin-right "8px" :margin-left "4px" :flex-grow 1)
                              (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap)
                              (:title k))}
             (or (not-empty (items-model/item-label item)) "untitled")]]
           (for [[i text] (map-indexed vector (take 3 excerpts))]
             ^{:key i}
             [:div {:class (cx (css :font-size "14px" :margin-top "4px" :padding-left "28px")
                               (css :overflow :hidden :text-overflow :ellipsis :white-space :nowrap)
                               (:text k))}
              text])]])])))

(defn panel
  "The backlinks of doc `item-id` at the end of the page, when they are open.
  Original: oai under KMi (the doc's footer)."
  [item-id _]
  (when (<sub ::state/open? item-id)
    (let [links (<sub ::state/backlinks item-id)]
      [:div {:data-wc "backlinks" :role "region" :aria-label "Backlinks"
             :class (css :padding-top "26px" :padding-bottom "20px")
             :style {:max-width "var(--ideal-text-width, 700px)" :margin "0 auto"}}
       [heading links (colors false)]
       [rows links false]])))

(defn- board-menu
  "The backlinks of board `item-id` as a menu under the titlebar button
  `anchor-`; a click outside it or Escape closes it."
  [item-id anchor-]
  (r/with-let [menu-id (str (gensym "backlinks-menu"))
               closed? (atom false)
               close! #(when-not @closed? (reset! closed? true) (flow/dispatch ::state/toggle-open item-id))
               on-down (fn [^js e]
                         (let [t (.-target e)]
                           (when-not (or (some-> (js/document.getElementById menu-id) (.contains t))
                                         (some-> @anchor- (.contains t)))
                             (close!))))
               on-key (fn [^js e] (when (= "Escape" (.-key e)) (.stopPropagation e) (close!)))
               _ (js/document.addEventListener "pointerdown" on-down true)
               _ (js/document.addEventListener "keydown" on-key true)]
    (let [links (<sub ::state/backlinks item-id)]
      [fixed-menu/fixed-menu {:el- anchor- :align {:x-align :right :y-distance 6} :shrink-to-viewport? true}
       [controls/popover {:id menu-id :size :medium
                          :class (css :width "360px" :overflow-y :auto :position :relative :padding "16px")}
        [:div {:data-wc "backlinks" :role "region" :aria-label "Backlinks"}
         [heading links (colors true)]
         [rows links true]]]])
    (finally
      (js/document.removeEventListener "pointerdown" on-down true)
      (js/document.removeEventListener "keydown" on-key true))))

(defn button
  "The titlebar's button that shows or hides the backlinks of `item`."
  [item]
  (r/with-let [anchor- (atom nil)]
    (let [item-id (:item-id item)
          open? (<sub ::state/open? item-id)]
      [:<>
       [titlebar/group-button {:aria {:label (if open? "Hide backlinks" "Show backlinks") :pressed (boolean open?)}
                               :tooltip (if open? "Hide backlinks" "Show backlinks")
                               :selected? (boolean open?)
                               :data-wc "backlinks-button"
                               :ref #(reset! anchor- %)
                               :on-click #(flow/dispatch ::state/toggle-open item-id)}
        [icon {:icon :backlinks-20}]]
       (when (and open? (= :board (file/file-type item)))
         [board-menu item-id anchor-])])))
