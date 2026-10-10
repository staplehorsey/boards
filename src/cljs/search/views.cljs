(ns search.views
  "The global search popup: a field over the boards, folders and objects of
  the workspace, opened from the titlebar's magnifier (defmod-j). Original:
  search.views (search-views-popup); the results come from the local library
  (search.state.combined-menu) instead of the server's index."
  (:require [clojure.string :as str]
            [common.elevated :refer [elevated]]
            [common.fancy-input :refer [fancy-input]]
            [common.icon :refer [icon]]
            [file.model :as file]
            [items.model :as model]
            [items.state]
            [page.search.state :as page-search]
            [page.search.views :as page-search-views]
            [reagent.core :as r]
            [items.views.meta :as meta]
            [items.url]
            [red.keyboard.views :as kb]
            [red.router]
            [search.state.combined-menu :as menu]
            [search.views.global]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- heading [text]
  [:h2 {:class (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "12px" :font-weight 700 :line-height 1
                        :letter-spacing ".75px" :color (v :fg-subtlest-elevated) :margin-bottom "2px"
                        :padding-block "6px" :padding-inline "14px" :text-transform :uppercase))}
   text])

(defn close!
  "Closes the popup, forgets the search, and gives the page the keys back.
  Original: close, reset and restore-content-focus."
  []
  (flow/dispatch ::menu/close)
  (flow/dispatch :search.views.global/restore-content-focus)
  (flow/dispatch ::menu/reset)
  (flow/dispatch ::page-search/reset))

(defn toggle! []
  (if @(flow/subscribe ::menu/open?) (close!) (flow/dispatch ::menu/open-global-search)))

(defn- open! [item]
  (flow/dispatch :red.router/go @(flow/subscribe :items.url/labeled-route item))
  (close!))

(defn- row [{:keys [item title detail on-click]}]
  [:button {:type :button
            :class (css :display :flex :align-items :center :width "100%" :min-height "32px" :padding-inline "14px"
                        :color (v :fg-base-elevated) :text-align :left
                        "&:hover" {:background-color (v :bg-menu-item-elevated-hover)})
            :on-click (or on-click #(open! item))}
   [meta/item-icon item {:class (css :margin-right "8px")}]
   [:span {:class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1
                       :overflow :hidden :text-overflow :ellipsis :white-space :nowrap)}
    title]
   (when detail
     [:span {:class (css :margin-left "8px" :color (v :fg-subtler-elevated) :font-size "13px" :overflow :hidden
                         :text-overflow :ellipsis :white-space :nowrap)}
      detail])])

(defn- results [text scope]
  (let [{:keys [items objects]} (<sub ::menu/results text)
        file-scope? (= :file (:item-type scope))]
    [:div {:class (css :overscroll-behavior :contain :overflow-y :auto)}
     (cond
       (str/blank? text) nil
       (and scope (= :page (file/file-type scope))) [page-search-views/results text scope]
       (and (empty? items) (empty? objects)) [:div {:class (css :padding-block "8px")} [heading "No results"]]
       :else
       [:div {:class (css :padding-block "8px")}
        (when (seq items)
          [:<> [heading "Boards and folders"]
           (for [i items] ^{:key (:item-id i)} [row {:item i :title (model/item-label i)}])])
        (when (seq objects)
          [:<> [heading (if file-scope? (str "In this " (model/item-type-name scope)) "On boards")]
           (for [{:keys [object board text]} objects]
             ^{:key (:item-id object)}
             [row (if file-scope?
                    {:item board :title text :on-click #(flow/dispatch ::menu/go-to-object object)}
                    {:item board :title text :detail (model/item-label board)})])])])]))

(defn- popup []
  (let [text (<sub ::menu/search-text)
        ;; The file a search is limited to (Search in this board…, file-find).
        scope (when-let [id (<sub ::menu/scope-id)] (<sub :items.state/item id))
        label (<sub ::menu/scope-label scope)]
    [:div {:id "search-views-popup"
           :class (css :position :fixed :top "43px" :right "20px" :width "400px" :max-width "calc(100% - 16px)" :z-index 900)}
     [kb/bindings {"esc" #(do (close!) true)}]
     [:form {:action "" :role :search :on-submit #(.preventDefault %)
             :class (css :background-color (v :bg-raised-elevated) :border-radius "10px" :display :flex
                         :flex-direction :column :min-height 0 :box-shadow (v :shadow-subtle-elevated) :overflow :visible)}
      [:div {:class (css :position :relative)}
       [fancy-input {:variant :search :auto-focus true :max-length 512
                     :placeholder (if scope (str "Search in " label) "Search workspace")
                     :aria-label "search text" :type :search :auto-complete "off" :spell-check false
                     :value text
                     ;; Letters are the field's, not the board's tool keys.
                     :on-key-down (fn [^js e]
                                    (.stopPropagation e)
                                    (case (.-key e)
                                      "Escape" (close!)
                                      ;; In a doc, Enter steps through the matches.
                                      "Enter" (when (and scope (= :page (file/file-type scope)))
                                                (.preventDefault e)
                                                (flow/dispatch ::page-search/step (:item-id scope) text (if (.-shiftKey e) -1 1)))
                                      nil))
                     :on-change #(do (flow/dispatch ::page-search/reset)
                                     (flow/dispatch-sync ::menu/set-search-text (.. % -target -value)))}]
       [:button {:type :button :tab-index -1 :aria-label "Close"
                 :on-click #(close!)
                 :class (css :position :absolute :right 0 :top 0 :bottom 0 :padding-inline "11px" :display :flex
                             :align-items :center :justify-content :center :opacity ".9" :border-style :none
                             :background-color "#0000" :color (v :fg-subtler-elevated))}
        [icon {:icon :close-16}]]]
      [:div {:class (css :display :flex :align-items :center :border-bottom-right-radius "10px" :border-bottom-left-radius "10px")}
       [:div {:class (css :display :flex :align-items :center :gap "1px" :min-height "36px" :padding-inline "8px"
                          :background-color (v :bg-raised-elevated) :border-bottom-right-radius "10px"
                          :border-bottom-left-radius "10px" :flex-grow 1)}
        [:button {:type :button :data-wc "search-tab-everything" :aria-pressed true
                  :class (css :font-family "Dinsical,system-ui,sans-serif" :font-size "14px" :font-weight 500 :line-height 1
                              :align-items :center :display :flex :padding-block "4px" :padding-inline "8px"
                              :border-radius "4px" :white-space :nowrap :color (v :fg-base-elevated)
                              :background-color (v :bg-menu-item-elevated-hover) :box-shadow (v :shadow-subtler-elevated))}
         (cond (#{"Private" "Team"} label) label
               scope (str/capitalize (model/item-type-name scope))
               :else "Workspace")]]]
      [results text scope]]]))

(defn- click-outside
  "Closes the search on a click anywhere outside the popup (the page under it then has the click).
  Original: the popup's on-click-outside (asd, HS)."
  []
  (r/with-let [on-click (fn [^js e]
                          (when-not (some-> (js/document.getElementById "search-views-popup") (.contains (.-target e)))
                            (flow/dispatch ::menu/close)
                            (flow/dispatch ::menu/reset)
                            (flow/dispatch ::page-search/reset)))
               _ (js/document.addEventListener "click" on-click)]
    nil
    (finally (js/document.removeEventListener "click" on-click))))

(defn search-popup
  "Shown while the global search is open."
  []
  (when (<sub ::menu/open?) [:<> [click-outside] [elevated {} [popup]]]))
