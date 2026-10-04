(ns board.canvas.views.contextmenu
  "The board's context menu. Original: context-menu*
  :board.canvas.views.contextmenu/board (main.js:489067) and its parts (ZIg,
  IIg, SOg, POg, QOg, IOg, zOg; main.js:282345-282420, 307450-307524).
  TODO(port): the menus for selected objects (LIg, NIg, MIg, KIg, OIg, HGg),
  copying as an image or SVG (BGg, DGg), the board position link (UIg), the
  paste item (TIg) and adding comments (J5)."
  (:require [app.context-menu.views :as context-menu]
            [board.contextbar.views.controls :as c]
            [board.selection.state]
            [board.state.access]
            [board.viewport.state :as viewport]
            [common.icon :refer [icon]]
            [clojure.string :as str]
            [common.menu :refer [menu-item menu-separator]]
            [items.state.access]
            [red.clipboard :as clipboard]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- notice
  "Original: IOg."
  [& children]
  (into [:div {:class "us-86e79ae0 us-7d0a423a us-bf33847e us-4d52580f us-fee1c6a6 us-22d31bd0 us-b450bb35 us-15489daa us-921d9c17 us-82300c37 us-6cb237f2"}]
        children))

(defn- grant-button
  "Original: zOg."
  [{:keys [class on-click]}]
  [:button {:type :button
            :class (cx "us-86e79ae0 us-65cc9983 us-0874e10e us-095ad1d2 us-18c54492 us-79b3c251 us-50dda559 us-34abd5e5 us-4d52580f us-b9d34e25 us-a5e9ca9a us-b450bb35 us-089367ae us-3965c3a6 us-f24a24a4 us-4afe09e7 us-a065b0d5 us-99f4ec72"
                       class)
            :on-click on-click}
   [icon {:icon :lock-unlocked-20 :class (cx (css :color (v :fg-on-color)) (css :margin-right "4px"))}]
   [:span "Grant clipboard access"]])

(defn- grant-access-notice
  "Original: POg."
  []
  [notice
   [:div "To " (str/join " or " (cond-> [] (not (clipboard/can-write?)) (conj "copy")
                                                (not (clipboard/can-read?)) (conj "paste")))
    ", please enable clipboard access:"]
   [grant-button {:class "us-4504a96e us-211be567 us-96d6d5eb" :on-click clipboard/prompt-read!}]])

(defn- shortcut-notice
  "Original: QOg."
  []
  [notice
   (when-not (clipboard/can-write?)
     [:p "To copy, please use " [c/keys-label [c/mod-key "C"]] " shortcut."])
   (when-not (clipboard/can-read?)
     [:p "To paste, please use " [c/keys-label [c/mod-key "V"]] " shortcut."])])

(defn- clipboard-notice
  "Original: SOg."
  [{:keys [can-paste?]}]
  (let [write @clipboard/write-permission
        read @clipboard/read-permission]
    (cond
      (and (not can-paste?) (= :prompt write)) [grant-access-notice]
      (or (and can-paste? (= :prompt read)) (= :prompt write)) [grant-access-notice]
      (or (and can-paste? (not= :granted read)) (not= :granted write)) [shortcut-notice])))

(defn- board-menu
  "The menu on the empty board. Original: ZIg."
  [vk {:keys [left top]}]
  (let [pos (<sub ::viewport/window->board-pos vk {:x left :y top})
        can-paste? (<sub :board.state.access/readwrite? vk)]
    [:<>
     [menu-item {:title "Copy as image" :icon :copy-as-image-20 :on-click (fn [] nil)
                 :shortcut [c/mod-key c/shift-key "C"]}]
     [menu-item {:title "Copy as SVG" :icon :copy-as-svg-20 :on-click (fn [] nil)}]
     [menu-item {:title "Copy link to board position" :icon :link-to-object-20 :on-click (fn [] nil)}]
     [menu-separator]
     (when (and (<sub :items.state.access/can-comment? (:file-id vk)) (not (:embed? vk)))
       [menu-item {:title "Add comment" :icon :comment-outline-20 :on-click (fn [] nil)
                   :shortcut [c/mod-key c/alt-key "M"]}])
     [menu-separator]
     [menu-item {:title "Zoom in" :icon :zoom-in-20 :shortcut ["="]
                 :on-click #(flow/dispatch ::viewport/zoom-in vk pos)}]
     [menu-item {:title "Zoom out" :icon :zoom-out-20 :shortcut ["-"]
                 :on-click #(flow/dispatch ::viewport/zoom-out vk pos)}]
     [menu-item {:title "Zoom to 100%" :icon :zoom-to-100-20 :shortcut ["0"]
                 :on-click #(flow/dispatch ::viewport/reset-zoom vk pos)}]
     [menu-item {:title "Zoom to content" :icon :zoom-to-content-20 :shortcut ["1"]
                 :on-click #(flow/dispatch ::viewport/zoom-to-content vk)}]
     [clipboard-notice {:can-paste? can-paste?}]]))

(defmethod context-menu/context-menu* ::board [{:keys [pos props]}]
  (let [vk (:viewport-key props)]
    (when (empty? (<sub :board.selection.state/selected-object-ids vk))
      [board-menu vk pos])))
