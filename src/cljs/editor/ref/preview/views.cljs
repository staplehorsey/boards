(ns editor.ref.preview.views
  "The preview card of a mentioned board or doc: 300×157 above the mention
  (13 px off), the board's picture or the doc's first lines. Original:
  editor.ref.preview.views (render-preview* of a file: Ddn with ehn and the
  file's thumbnail, rvi)."
  (:require [board.share.out :as board-out]
            [clojure.string :as str]
            [editor.core.model.nodes :as nodes]
            [editor.ref.preview.state :as state]
            [items.model :as model]
            [items.state]
            [page.model]
            [theme.state.token :as token]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private width 300)
(def ^:private height 157)
(def ^:private offset 13)

(defn- board-picture [id]
  (let [_ (<sub :items.state/parent-children id)
        _ (board-out/refresh-thumbnail! id)]
    [:div {:data-wc "ref-preview-board"
           :style {:position :absolute :inset 0 :background-color (token/theme-csscol id :canvas) :background-size :cover
                   :background-position :center
                   :background-image (when-let [url (:url (get @board-out/thumbnails id))] (str "url(" url ")"))}}]))

(defn- doc-lines
  "The doc's first blocks, standing in for its picture."
  [item]
  (let [blocks (->> (vals (<sub :items.state/parent-children (:item-id item)))
                    (filter #(and (= :block (:item-type %)) (not (:deleted %))))
                    (sort-by #(str (get-in % [:data :idx])))
                    (map #(str/trim (nodes/text (:content (page.model/data->block (:data %))))))
                    (remove str/blank?)
                    (take 5))]
    [:div {:data-wc "ref-preview-doc"
           :style {:position :absolute :inset 0 :padding "14px 16px" :overflow :hidden :background "var(--us-bg-raised-fb5336af)" :color "var(--us-fg-base-3a2db074)"
                   :font-family "Dinsical,system-ui,sans-serif"}}
     [:div {:style {:font-weight 700 :font-size "15px" :margin-bottom "6px" :white-space :nowrap :overflow :hidden
                    :text-overflow :ellipsis}}
      (let [t (model/item-label item)] (if (seq t) t "Untitled doc"))]
     (for [[i line] (map-indexed vector blocks)]
       ^{:key i}
       [:div {:style {:font-size "12px" :line-height "17px" :color "var(--us-fg-subtle-ec02c4a4)" :white-space :nowrap :overflow :hidden
                      :text-overflow :ellipsis}}
        line])]))

(defn card
  "Shown while a mention is previewed."
  []
  (when-let [{:keys [item-id anchor]} (<sub ::state/preview)]
    (when-let [item (<sub :items.state/item item-id)]
      (let [{:keys [x y] w :width} anchor
            vw (or (some-> js/window .-innerWidth) 1200)
            left (max 8 (min (- vw width 8) (- (+ x (/ (or w 0) 2)) (/ width 2))))
            above? (> y (+ height offset 8))
            top (if above? (- y height offset) (+ y (or (:height anchor) 0) offset))]
        [:div {:data-wc "ref-preview" :role :tooltip :aria-label (model/item-label item)
               :on-mouse-enter #(flow/dispatch ::state/card-enter)
               :on-mouse-leave #(flow/dispatch ::state/card-leave)
               :on-click #(do (flow/dispatch ::state/close) (flow/dispatch (keyword "app.boot" "open-item") item-id))
               :style {:position :fixed :left (str left "px") :top (str top "px") :width (str width "px") :height (str height "px")
                       :z-index 1100 :border-radius "8px" :overflow :hidden :cursor :pointer
                       :box-shadow "0 4px 20px rgba(15,18,21,.18), 0 0 0 1px rgba(15,18,21,.06)"}}
         (if (= :page (get-in item [:data :file-type]))
           [doc-lines item]
           [board-picture item-id])]))))
