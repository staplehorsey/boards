(ns editor.nest.views
  "A doc's nest blocks: a board, doc or folder that lives in the doc (an item
  under it, whose :data :block says where it sits), shown as a frame with a
  title bar (the item's icon and name, which open it, and a button that
  expands or collapses it) and, expanded, a preview: a board's picture, a
  folder's items. A board starts expanded (:mode :embed), a doc or folder
  collapsed (:mode :nest). Original: the nest plugin of the page editor
  (nest-frame, nest-title, nest-open-item, nest-expand-collapse, board-embed-content;
  main.js:346100-346460)."
  (:require [board.share.out :as board-out]
            [common.icon :as common-icon]
            [file.model :as file]
            [items.model :as items-model]
            [items.state]
            [items.url]
            [theme.state.token :as token]
            [uni.flow :as flow :refer [<sub]]))

(defn expanded?
  "Whether nest block `block` of the item `item` is open: set by its button,
  else by its mode (a board's embed starts open)."
  [db block-id mode]
  (let [set (get-in db [::expanded block-id])]
    (if (nil? set) (= :embed mode) set)))

(flow/reg-sub ::expanded
              (fn [db block-id mode] (expanded? db block-id mode)))

(defn toggle
  "Opens or closes nest block `block-id`."
  [db block-id mode]
  (assoc-in db [::expanded block-id] (not (expanded? db block-id mode))))

(flow/reg-event ::toggle toggle)

(defn- kind
  "What the item is called on the button: \"board preview\", \"doc\", \"folder\"."
  [item]
  (cond
    (= :folder (:item-type item)) "folder"
    (= :multipage (:item-type item)) "multipage file"
    (= :page (file/file-type item)) "doc"
    :else "board preview"))

(defn- icon-of [item]
  (cond
    (= :folder (:item-type item)) :folder-outline-20
    (= :multipage (:item-type item)) :folder-outline-tabbed-20
    (= :page (file/file-type item)) :file-doc-outline-2-20
    :else :file-outline-board-20))

(defn- label [item]
  (let [t (items-model/item-label item)]
    (if (seq t) t "untitled")))

(defn- board-preview [item]
  (let [id (:item-id item)
        _ (<sub :items.state/parent-children id)
        _ (board-out/refresh-thumbnail! id)]
    [:div {:data-wc "board-embed-content" :aria-busy "false" :style {:position :absolute :inset 0 :overflow :hidden}}
     [:div {:style {:position :absolute :inset 0 :background-color (token/theme-csscol id :canvas)
                    :background-size :cover
                    :background-image (when-let [url (:url (get @board-out/thumbnails id))] (str "url(" url ")"))}}]]))

(defn- folder-items [item]
  (let [children (<sub :items.state/parent-children (:item-id item))]
    [:div {:style {:padding "8px 12px" :display :flex :flex-direction :column :gap "4px"}}
     (for [c (sort-by #(str (items-model/item-label %)) (remove #(or (:deleted %) (not (#{:file :folder :multipage} (:item-type %)))) (vals children)))]
       ^{:key (str (:item-id c))}
       [:a {:href (<sub :items.url/labeled-route c) :style {:display :flex :gap "8px" :align-items :center :color :inherit :text-decoration :none}}
        [common-icon/icon {:icon (icon-of c) :width 16 :height 16}]
        (label c)])]))

(defn nest-block
  "The frame of the nest block `block` ({:item-id :mode ...}) inside the
  block element `attrs`."
  [attrs {:keys [item-id mode]}]
  (let [item (<sub :items.state/item item-id)
        open? (<sub ::expanded item-id mode)
        embed? (= :embed mode)
        route (when item (<sub :items.url/labeled-route item))
        trap [:span {:content-editable true :suppress-content-editable-warning true
                     :class "selection-trap us-02a20706 us-3d0e5c37 us-3d8ee0f3 us-a7b331c0 us-e2682575 us-29a0b051 us-968353c9 us-4286499f"}
              "﻿"]
        what (when item (kind item))
        frame [:div {:class "nest-frame us-74dc83da us-72d8abfb us-70ba5c6d us-193fa91d us-49cc43dd us-095ad1d2 us-4c8942f4 us-14d2eb58 us-4bff2973"
                     :content-editable false :data-wc "nest-frame" :data-nest-path (str item-id)
                     :style (when-not embed? {:margin-left "0px"})}
               [:div {:class (str "us-095ad1d2 "
                                  (if (and embed? open?) "us-3e023bb5 us-acdfbe15" "us-ba07f631")
                                  " us-18c54492 us-a8fc59d1 us-f24a24a4 us-201f068d us-a29ad855 us-1f9b0070")
                      :content-editable false :data-wc "nest-title"}
                [:a {:class "us-67864eea us-3cab86ec us-2f32db7d us-095ad1d2 us-18c54492 us-201f068d us-7c5ecf85 us-8a5ccbd4 us-7fec18f9 us-92cab5c4 us-68b53c54 us-a6fca032 us-c6376545"
                     :content-editable false :data-wc "nest-open-item" :href route}
                 [:span {:class "us-095ad1d2 us-f24a24a4" :aria-hidden true :style {:width "16px" :height "16px" :padding "0px"}}
                  (when item [common-icon/icon {:icon (icon-of item) :width 16 :height 16}])]
                 [:span {:class "us-dae0b73e us-7abbff65 us-bc32e561"} (if item (label item) "untitled")]]
                (let [text (str (if open? "Collapse " "Expand ") what)]
                  [:button {:type "button" :content-editable false :aria-expanded (boolean open?)
                            :aria-description text :aria-label text :data-wc "nest-expand-collapse"
                            :class "us-67864eea us-095ad1d2 us-18c54492 us-53606eab us-f24a24a4 us-f8e0cc40 us-0b5f42c2 us-92cab5c4 us-41de6933 us-089367ae us-c6376545 us-b5adf7fe"
                            :on-mouse-down #(.preventDefault %)
                            :on-click (fn [^js e] (.preventDefault e) (flow/dispatch ::toggle item-id mode))}
                   [common-icon/icon {:icon :caret-down-16 :width 16 :height 16
                                      :style (when-not open? {:transform "rotate(-90deg)"})}]])]
               (when (and open? item)
                 (if (= "board preview" what)
                   [:div {:class "us-4bff2973 us-bfe81ea2" :style {:padding-top "75%"}} [board-preview item]]
                   [folder-items item]))]]
    (when item
      [:div attrs trap
       (if embed?
         [:div {:class "us-498f0012 us-4bff2973 us-2f32db7d" :content-editable false
                :style {:width "calc(var(--ideal-text-width) - 0)" :margin-left "0px"}} frame]
         frame)
       trap])))
