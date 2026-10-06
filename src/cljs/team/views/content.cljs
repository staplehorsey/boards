(ns team.views.content
  "A section page (My boards): its own header with the section name, its
  actions and search, above the folder content. Original: team.views.content
  (HRi/IRi, kQi, cQi, $Pi, ZPi, bQi; main.js:365764-365900, 366636-366670)."
  (:require [file.titlebar.views :as file-titlebar]
            [folder.multiselect.views :as multiselect]
            [folder.views.content :as folder]
            [items.model :as model]
            [items.state :as items]
            [items.views.content :as content]
            [items.views.titlebar :as titlebar]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defn- private? [section] (= :section (:item-type section)))

(defn- title
  "The section name and its actions. Original: ZPi."
  [{:keys [section]}]
  (let [private? (private? section)]
    ;; TODO(port): team sections show the favorites star (xgi) and the sync indicator (n3h).
    [:div {:class (css :align-items :center :display :flex :justify-content :center)}
     ;; A team section has its icon, which can be changed (the original keeps it in the team).
     (when-not private? [titlebar/item-icon {:item section :size 16}])
     [titlebar/crumb {:title (model/item-label section)
                      :container* :h1
                      :class (if private? (css :margin-left "6px") (css :margin-left "2px"))
                      :all-caps? private?}]
     [titlebar/more {:item section}]]))

(defn- left-side
  "Original: $Pi."
  [{:keys [section] :as props}]
  ;; TODO(port): the mini layout (YPi) and the team members button (WPi).
  [:div {:class (css :align-items :center :display :flex :flex-grow 1 :justify-content :flex-start :position :relative)}
   [:div {:class (css :display :flex :align-items :center)}
    [title props]]])

(defn- right-side
  "Original: bQi."
  [_]
  ;; TODO(port): plan limits (Jgi), the agent button (rdi), the private
  ;; badge for real teams (EPi), :titlebar-actions* and the visitor log in
  ;; buttons (hte).
  [:div {:class (css :flex-grow 0 :flex-shrink 0 :display :flex :justify-content :flex-end :align-items :center)}
   [file-titlebar/search-button]])

(defn- bar
  "Original: cQi."
  [props]
  [titlebar/bar {:style {:box-shadow nil}}
   [left-side props]
   [right-side props]
   [multiselect/banner {:item (:section props)}]])

(defn- header
  "Original: kQi."
  [props]
  ;; TODO(port): section tabs (jQi) when a section has more than one.
  [:header {:class (css :box-shadow (v :titlebar-shadow) :position :relative :z-index 2)}
   [bar props]])

(defn- section-content
  "Original: HRi."
  [{:keys [section]}]
;; The empty-state image (Jqi) comes from folder.views.grid/folder-items.
  [:div {:class (css :display :flex :flex-direction :column :height "100%" :width "100%")}
   [header {:section section}]
   [:div {:class (css :flex 1 :position :relative)}
    ;; Original: lQi (the banner's offset below a header without tabs).
    [folder/folder {:section section :multiselect-top (+ 48 74 -30)}]]])

;; Original: IRi. Team sections (wQi) and shared sections (FRi) aren't in the
;; local library.
(defmethod content/content* :section [section _]
  (if (<sub ::items/children-loaded? (:item-id section))
    [section-content {:section section}]
    [:<>]))

;; Original: WBg :section. The page draws its own header.
(defmethod titlebar/titlebar* :section [_] nil)
