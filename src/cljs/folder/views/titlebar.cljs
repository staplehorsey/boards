(ns folder.views.titlebar
  "The titlebar of a folder page: its breadcrumbs, icon, name and actions.
  Original: xyi/vyi/wyi/hyi (main.js:359219-359400, 511741)."
  (:require [file.titlebar.views :as file-titlebar]
            [folder.multiselect.views :as multiselect]
            [items.share.views]
            [items.trash.state]
            [items.views.titlebar :as titlebar]
            [uni.core :refer [css]]
            [uni.flow :refer [<sub]]))

(defn- left-side
  "Original: vyi. The template library folder (:library.state/library-folder-id?)
  isn't in the local library, so every folder shows its breadcrumbs."
  [item]
  [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0)}
   [:f> titlebar/breadcrumbs {:item item}]
   [titlebar/item-icon {:item item}]
   [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0 :width 0)}
    [titlebar/title {:item item :shrink? true}]
    ;; Original: hyi (only for items the user may change). Leaving pinlists
    ;; and authed editor workspaces don't apply locally.
    (when (and (= :readwrite (:access item))
               (not (<sub :items.trash.state/item-or-parent-removed? (:item-id item))))
      [titlebar/more {:item item}])
    ;; The favorites star (xgi) shows for signed-in users of a server (Ev), never locally.
    [titlebar/favorite-star {:item item}]]])

(defn- right-side
  "Original: wyi. Templates (ugi), backlinks (Fhj), plan limits (Jgi) and
  the visitor log in buttons (hte) don't apply locally, and sharing (ogi)
  shows nothing for folders. Search (Kgi), then the agent (rdi)."
  [item]
  [:div {:class (css :display :flex :align-items :center :flex-shrink 0)}
   [items.share.views/share-button {:item item}]
   [titlebar/item-type-actions* {:item item}]
   [file-titlebar/search-button]
   [titlebar/agent-button]])

(defmethod titlebar/titlebar* :folder [{:keys [item]}]
  ;; Original: xyi. Tabbed folders (:multipage) draw their
  ;; own bar (multipage.views).
  [titlebar/bar {}
   [left-side item]
   [right-side item]
   [multiselect/banner {:item item}]])
