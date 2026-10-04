(ns common.menu
  "Menu rows and separators, shared by menus and context menus."
  (:require [board.contextbar.views.controls]
            [common.icon]
            [uni.core :refer [css cx]]))

(defn menu-item
  "A row of a menu. Original: $W.mQ."
  [{:keys [icon title shortcut on-click class disabled?]}]
  [:div {:class (cx "us-427a464e" (if disabled? "us-e2682575 us-2b68105a" "us-e2e9a420 us-52002ea7") class)
         :role "menuitem" :on-click (when-not disabled? on-click)}
   (when icon [common.icon/icon {:icon icon :width 38 :height 38
                                  :class (cx (css :color "var(--us-fg-base-elevated-88b39708)") (css :flex-shrink 0))}])
   (into [:div {:class (cx (if icon "us-8a0df3b3" "us-d20f214e") "us-8a5ccbd4 us-687a0a88")}] (if (string? title) [title] title))
   (when shortcut
     [:div {:class "shortcut us-095ad1d2"} [board.contextbar.views.controls/keys-label shortcut]])])

(defn menu-separator
  "Original: $W.tQ."
  []
  [:div {:class "us-77b15b5f us-5ae4aaf0 us-017adda1 us-f24a24a4 us-e2682575 us-95c9b31d" :data-menu-separator true}])
