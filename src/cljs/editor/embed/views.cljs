(ns editor.embed.views
  "A doc's embed block: while it is new, a field for what to embed (an address,
  an embed code, or the name of a board, doc or folder to search for); then a
  workspace item in the frame of a nest block, a player of a known provider in
  a frame, or a link card. Original: editor.embed.views (render-embed*,
  boards-embed*) and the input mode of editor.embed.input-mode.state."
  (:require [common.icon :refer [icon]]
            [editor.core.views.field :as field]
            [editor.embed.model :as model]
            [editor.embed.state :as state]
            [editor.core.views.input]
            [editor.selection.dom :as selection-dom]
            [editor.nest.views :as nest-views]
            [items.model :as items-model]
            [items.state]
            [reagent.core :as r]
            [task.embed.views :as task-views]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private width "var(--ideal-text-width)")

(defn- icon-of [item]
  (case (:item-type item)
    :folder :folder-outline-20
    :multipage :folder-outline-tabbed-20
    (if (= :page (get-in item [:data :file-type])) :file-doc-outline-2-20 :file-outline-board-20)))

(defn- input-mode
  "The field of a new embed. Enter embeds the address or embed code typed, or
  the result lit; the arrows light the results; Backspace in the empty field,
  or Escape, takes the embed away."
  [editor-id block-id]
  (let [text (r/atom "") selected (r/atom 0)]
    (fn [editor-id block-id]
      (let [rs (if (model/address @text) [] (state/results @flow/app-db @text editor-id))
            ;; The doc has the keyboard again, on the block embedded (selected, as the original's).
            back! (fn []
                    (swap! flow/app-db assoc :editor.core.views.input/caret [block-id 0])
                    (some-> @selection-dom/current :place-caret! (apply [])))
            choose! (fn [item] (flow/dispatch-sync ::state/set-embed editor-id block-id {:item-id (:item-id item)}) (back!))]
        [:div {:data-wc "embed-input" :content-editable false
               :style {:width width :margin "0 auto" :box-sizing :border-box :border "1px solid var(--us-border-subtle-7ef9e9b5)"
                       :border-radius "6px" :background "var(--color-card-bg, var(--us-bg-base-4315fdef))" :padding "6px 12px" :font-size "var(--page-fs)"}}
         [:input {:type :text :auto-focus true :default-value "" :ref #(field/keep-native-events! % (fn [v] (reset! text v) (reset! selected 0))) :placeholder "Enter URL, embed code, or search…"
                  :aria-label "Enter URL, embed code, or search…"
                  :on-key-down (fn [^js e]
                                 (.stopPropagation e)
                                 (case (.-key e)
                                   "Enter" (do (.preventDefault e)
                                               (if (model/address @text)
                                                 (do (flow/dispatch-sync ::state/embed-text editor-id block-id @text) (back!))
                                                 (when-let [item (nth rs @selected nil)] (choose! item))))
                                   "ArrowDown" (do (.preventDefault e) (when (seq rs) (swap! selected #(mod (inc %) (count rs)))))
                                   "ArrowUp" (do (.preventDefault e) (when (seq rs) (swap! selected #(mod (dec %) (count rs)))))
                                   "Escape" (do (.preventDefault e) (flow/dispatch-sync ::state/remove-embed editor-id block-id))
                                   "Backspace" (when (empty? @text)
                                                 (.preventDefault e)
                                                 (flow/dispatch-sync ::state/remove-embed editor-id block-id))
                                   nil))
                  :on-mouse-down #(.stopPropagation %)
                  :style {:width "100%" :border 0 :outline 0 :background :none :font "inherit" :color "inherit" :padding "4px 0"}}]
         (when (seq rs)
           [:div {:role "listbox" :style {:border-top "1px solid var(--us-border-subtle-7ef9e9b5)" :margin "4px -12px 0" :padding "4px 6px"}}
            (for [[i item] (map-indexed vector rs)]
              ^{:key (str (:item-id item))}
              [:div {:role "option" :aria-selected (= i @selected)
                     :on-mouse-down (fn [^js e] (.preventDefault e) (choose! item))
                     :style {:display :flex :align-items :center :gap "8px" :padding "6px" :border-radius "4px" :cursor :pointer
                             :font-size "0.85em" :background (when (= i @selected) "var(--us-bg-menu-item-hover-a410e71c)")}}
               [icon {:icon (icon-of item) :width 16 :height 16}]
               (or (not-empty (items-model/item-label item)) "untitled")])])]))))

(defn- link-card [url]
  [:a {:href url :target "_blank" :rel "noopener noreferrer" :data-wc "embed-card" :content-editable false
       :style {:display :flex :align-items :center :gap "10px" :width width :margin "0 auto" :box-sizing :border-box
               :padding "12px 14px" :border "1px solid var(--color-card-border, var(--us-border-base-1a2a8605))" :border-radius "6px" :color :inherit
               :text-decoration :none :font-size "var(--page-fs)"}}
   [icon {:icon :link-20 :width 20 :height 20}]
   [:span {:style {:display :flex :flex-direction :column :min-width 0}}
    [:span {:style {:font-weight 600}} (or (model/host-of url) url)]
    [:span {:style {:overflow :hidden :text-overflow :ellipsis :white-space :nowrap :font-size "0.85em"
                    :color "var(--us-fg-subtle-ec02c4a4)"}} url]]])

(defn- player [{:keys [src aspect-ratio height]} url]
  [:div {:data-wc "embed-frame" :content-editable false
         :style {:width width :margin "0 auto"}}
   [:div {:style {:position :relative :overflow :hidden :border-radius "6px"
                  :height (some-> height (str "px")) :padding-top (when aspect-ratio (str (/ 100 aspect-ratio) "%"))}}
    [:iframe {:src src :title (or (model/host-of url) "Embed") :loading "lazy" :frame-border 0
              :allow "fullscreen; picture-in-picture; encrypted-media; clipboard-write"
              :sandbox "allow-scripts allow-same-origin allow-popups allow-presentation allow-forms"
              :style {:position :absolute :inset 0 :width "100%" :height "100%" :border 0}}]]])

(def ^:private trap
  [:span {:content-editable true :suppress-content-editable-warning true
          :class "selection-trap us-02a20706 us-3d0e5c37 us-3d8ee0f3 us-a7b331c0 us-e2682575 us-29a0b051 us-968353c9 us-4286499f"}
   "﻿"])

(defn- item-embed
  "An item embedded: a task as its card (task.embed.views), any other in the nest frame."
  [attrs item-id]
  (let [item (<sub :items.state/item item-id)]
    (if (= :task (:item-type item))
      [:div attrs trap [task-views/task-embed item] trap]
      [nest-views/nest-block attrs {:item-id item-id :mode :embed}])))

(defn block
  "The embed block `block` of doc `editor-id` inside the block element `attrs`."
  [attrs editor-id block-id {:keys [item-id url]}]
  (let [attrs (-> attrs (update :class str " embed") (dissoc :style) (assoc :style {:margin "13px auto" :position :relative}))]
    (cond
      item-id [item-embed attrs item-id]
      url [:div attrs trap [:div {:data-wc "embed" :content-editable false}
                            (if-let [f (model/frame url)] [player f url] [link-card url])]
           trap]
      :else [:div attrs trap [input-mode editor-id block-id] trap])))
