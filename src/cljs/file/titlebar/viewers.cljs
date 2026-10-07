(ns file.titlebar.viewers
  "The people viewing a file with you, in its titlebar: their avatars (up to
  four, then a count), a tooltip saying who is online, and a menu listing them
  all with a Follow button, which makes your view of the board go where theirs
  goes (board.multiplayer.views/follow-controller) until you move it yourself.
  Original: aei (the bar), Qdi (an avatar), Sdi (the stack), Xdi (the menu),
  Ndi (a row), Fdi (the Follow button), Rdi (your own row) and Udi (the
  tooltip's words; main.js:347990-348140).
  Who is viewing comes from the presence of the others on the board
  (board.multiplayer.state); the local app has none."
  (:require [account.state.user]
            [board.contextbar.views.controls :as controls]
            [board.multiplayer.state :as mp]
            [file.state.viewers :as viewer-state]
            [common.avatar :as avatar]
            [common.fixed-menu :as fixed-menu]
            [common.tooltip :refer [tooltip]]
            [items.views.titlebar :as titlebar]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private menu-id (str (gensym "viewers-menu")))

(def ^:private max-avatars
  "Avatars shown before the rest are counted. Original: aei (4 of more than 5)."
  4)

(defn- viewer-avatar [{:keys [color initials name]} size]
  [avatar/avatar {:avatar {:color color :initials initials :name name} :size size}])

(defn- follow-button [file-id {:keys [connection name]}]
  (let [following? (= connection (<sub ::mp/following file-id))]
    [:button {:type :button :data-wc "follow-viewer" :aria-pressed (boolean following?)
              :aria-label (str (if following? "Stop following " "Follow ") name)
              :on-click #(flow/dispatch (if following? ::mp/unfollow ::mp/follow) file-id (when-not following? connection))
              :style {:border-radius "4px" :padding "4px 8px" :cursor :pointer :font-size "13px" :font-weight 500
                      :flex-shrink 0 :border-width "1px" :border-style :solid :font-family "inherit"
                      :background-color (if following? "var(--us-bg-button-primary-alt-44098fd7)" "transparent")
                      :color (if following? "#fff" "var(--us-fg-base-elevated-88b39708)")
                      :border-color (if following? "transparent" "var(--us-border-subtle-elevated-93bac843)")}}
     (if following? "Following" "Follow")]))

(defn- row [file-id {:keys [name] :as viewer}]
  [:div {:style {:display :flex :align-items :center :gap "8px" :padding "6px 8px" :border-radius "4px"}
         :data-wc "viewer-row"}
   [viewer-avatar viewer 24]
   [:div {:style {:flex 1 :min-width 0 :overflow :hidden :text-overflow :ellipsis :white-space :nowrap}}
    (or (not-empty name) "Someone")]
   [follow-button file-id viewer]])

(defn- self-row [user]
  (let [name (or (not-empty (:name user)) (:email user))]
    [:div {:style {:display :flex :align-items :center :gap "8px" :padding "6px 8px" :opacity ".8"}
           :data-wc "viewer-self"}
     [viewer-avatar {:color (mp/user-color (:user-id user)) :initials (viewer-state/initials name) :name name} 24]
     [:div (str "You (" name ")")]]))

(defn- menu [file-id viewers]
  [controls/popover {:id menu-id :style {:min-width "260px" :max-width "340px" :padding "8px"}}
   [:div {:role :menu :data-wc "viewers-menu"}
    [self-row (<sub :account.state.user/user)]
    (for [viewer viewers]
      ^{:key (str (:user-id viewer))} [row file-id viewer])]])

(defn bar
  "The viewers of file `file-id` as titlebar slot content, or nothing when
  nobody else is on the board."
  [file-id]
  (r/with-let [open- (r/atom false) anchor- (atom nil)]
    (let [viewers (viewer-state/viewers-in (<sub ::mp/file-users file-id))
          shown (take max-avatars viewers)
          ;; A crowd watching is counted, not listed.
          more (+ (- (count viewers) (count shown)) (<sub ::mp/watching file-id))]
      (when (or (seq viewers) (pos? more))
        [:<>
         [tooltip {:tooltip (when-not @open- (viewer-state/online-text viewers)) :alignment :bottom :distance 13}
          [:button {:type :button :ref #(reset! anchor- %) :data-wc "viewers" :aria-expanded @open-
                    :aria-label (viewer-state/online-text viewers)
                    :on-click (fn [e] (controls/show-popup! e open- menu-id))
                    :style {:display :flex :align-items :center :border :none :background :transparent :padding "0 6px"
                            :cursor :pointer :height "38px"}}
           (for [[i viewer] (map-indexed vector shown)]
             ^{:key (str (:user-id viewer))}
             [:span {:style {:display :flex :border-radius "50%" :box-shadow "0 0 0 2px var(--bg-titlebar,#fff)"
                             :margin-left (if (zero? i) 0 -8) :z-index (- 10 i)}
                     :title (str (:name viewer) " is viewing")}
              [viewer-avatar viewer 24]])
           (when (pos? more)
             [:span {:style {:margin-left "6px" :font-size "13px" :font-weight 500 :color "var(--us-fg-subtle-ec02c4a4)"}
                     :data-wc "viewers-more"}
              (str "+" more)])]]
         (when @open-
           [fixed-menu/fixed-menu {:el- anchor- :align {:x-align :right :x-distance 0 :y-distance 6}
                                   :shrink-to-viewport? true}
            [menu file-id viewers]])]))))

(defn slot
  "The titlebar slot of the viewers. Original: aei's group."
  [file-id]
  [titlebar/group [bar file-id]])
