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
            [common.button :as button]
            [board.contextbar.views.controls :as controls]
            [board.multiplayer.anonymous :as anonymous]
            [board.multiplayer.state :as mp]
            [file.state.viewers :as viewer-state]
            [common.avatar :as avatar]
            [common.fixed-menu :as fixed-menu]
            [common.tooltip :refer [tooltip]]
            [items.views.titlebar :as titlebar]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private menu-id (str (gensym "viewers-menu")))

(def ^:private max-avatars
  "Avatars shown before the rest are counted. Original: aei (4 of more than 5)."
  4)

(defn- viewer-avatar [{:keys [color initials name]} size]
  [avatar/avatar {:avatar {:color color :initials initials :name name} :size size}])

(defn- follow-button
  "Original: Fdi."
  [file-id {:keys [connection name]}]
  (let [following? (= connection (<sub ::mp/following file-id))]
    [button/styled-button {:variant (if following? :primary :secondary) :size :xxs :data-wc "follow-viewer"
                           :aria {:pressed (boolean following?) :label (str (if following? "Stop following " "Follow ") name)}
                           :class (css :width "70px" :padding-inline 0 :margin-left "10px" "us-294ce5b0")
                           :on-click (fn [^js e]
                                       (.stopPropagation e)
                                       (flow/dispatch (if following? ::mp/unfollow ::mp/follow) file-id (when-not following? connection)))}
     (if following? "Following" "Follow")]))

(def ^:private row-class
  "Original: Idi."
  (cx (css :display :flex :align-items :center :padding-block "8px" :padding-inline "14px"
           :border-bottom-color (v :border-subtle-elevated) :border-bottom-width "1px" :border-bottom-style :solid
           :font-size "14px" :line-height "17px")
      [(css "&:last-child" {:border-style :none})]))

(def ^:private name-class
  "Original: Ldi and Mdi."
  (css :flex-grow 1 :margin-left "12px" :overflow :hidden :font-weight 500 :white-space :nowrap :text-overflow :ellipsis))

(defn- row
  "Original: Ndi."
  [file-id {:keys [name] :as viewer}]
  [:div {:class row-class :data-wc "viewer-row"}
   [viewer-avatar viewer 32]
   [:div {:class name-class} (or (not-empty name) "Someone")]
   [follow-button file-id viewer]])

(defn- self-row [user]
  (let [{animal :name emoji :emoji} (anonymous/animal (:user-id user))
        name (or (not-empty (:name user)) (not-empty (:email user)) animal)]
    [:div {:class row-class :data-wc "viewer-self"}
     [viewer-avatar {:color (mp/user-color (:user-id user)) :name name
                     :initials (if (= name animal) emoji (viewer-state/initials name))} 32]
     [:div {:class name-class} (str "You (" name ")")]]))

(defn- menu [file-id viewers]
  ;; Original: Xdi, an AQ that takes part in the layer's layout (so the layer can keep it on screen).
  [controls/popover {:id menu-id :size :medium :class (css :overflow-y :auto :position :relative :width :max-content
                                                         :min-width "280px" :max-width "400px")}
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
                    ;; Original: aei's stack, 14px after the group before it and 10px before the next.
                    :class (css :display :flex :align-items :center :position :relative :margin-left "14px"
                                :margin-right "10px"
                                :cursor :pointer :height "38px")}
           (for [[i viewer] (map-indexed vector shown)]
             ^{:key (str (:user-id viewer))}
             ;; 24px avatars 22px apart, each but the last with the next one's ring cut out
             ;; (all of them when a count follows). Original: Qdi with its mask Pdi.
             [avatar/avatar {:avatar (select-keys viewer [:color :initials :name]) :size 24
                             :title (str (:name viewer) " is viewing")
                             :class (css :margin-left "-2px" :border-radius "12px")
                             :photo-wrapper-style (when (or (pos? more) (< i (dec (count shown))))
                                                    (let [m (avatar/mask-next 24 2 2)]
                                                      {:mask-image m :-webkit-mask-image m}))}])
           (when (pos? more)
             ;; Original: aei's count button.
             [:span {:class (css :min-width "24px" :height "24px" :padding-left "3px" :padding-right "4px"
                                 :border-radius "16px" :margin-left "-2px" :color (v :fg-accent-purple)
                                 :background-color (v :bg-theme-purple-subtler) :display :flex :align-items :center
                                 :justify-content :center :font-size "13px" :line-height 1 :font-weight 700)
                     :data-wc "viewers-more"}
              [:span {:class (css :transform "translate(-1px)")} (str "+" more)]])]]
         (when @open-
           [fixed-menu/fixed-menu {:el- anchor- :align {:x-align :right :x-distance 0 :y-distance 6}
                                   :shrink-to-viewport? true}
            [menu file-id viewers]])]))))

(defn slot
  "The titlebar slot of the viewers. Original: aei's group."
  [file-id]
  [titlebar/group [bar file-id]])
