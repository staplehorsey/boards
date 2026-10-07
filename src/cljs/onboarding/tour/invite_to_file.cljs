(ns onboarding.tour.invite-to-file
  "The tour for someone invited to a board: three cards (welcome, the
  toolbar, comments), shown once, when a new account opens a board after
  being invited to a file. Original: onboarding.tour.invite-to-file.state
  (account-new-enough?: within a day of signing up; can-see-tour?: a
  workspace, the invite's shared items, no automation) and
  onboarding.tour.invite-to-file.views (steps: PJi; the tour: RJi with the
  step card uJi; images BJi; main.js:364380-364560, 514462)."
  (:require [account.state.user]
            [app.api :as api]
            [common.button :as button]
            [items.state.select]
            [onboarding.tour.state :as tour]
            [uni.flow :as flow :refer [<sub]]))

(def tour-id :invite-to-file)

(def ^:private day-ms (* 24 60 60 1000))

(defn account-new-enough?
  "Original: sth (signed up within the last day)."
  [db]
  (let [created (some-> (get-in db [:user :created]) js/Date.parse)]
    (boolean (and created (not (js/isNaN created)) (< (js/Date.now) (+ created day-ms))))))

(defn can-see-tour?
  "Original: tth, with the open item a board."
  [db]
  (let [item (flow/sub db :items.state.select/item)]
    (boolean (and (api/server-mode?)
                  (account-new-enough? db)
                  (seq (get-in db [:user :invite-data :shared-item-ids]))
                  (= :file (:item-type item))
                  (= :board (get-in item [:data :file-type]))))))

(tour/register! tour-id can-see-tour?)

(def ^:private images
  "Original: BJi."
  {:intro "/s/images/tour/invite-to-file/intro_f5dc6e3b4a2d02e2258cf3c586b95fc9.png"
   :toolbar "/s/images/tour/invite-to-file/toolbar_a07628828b7a801b26abef9c082bf693.png"
   :comment "/s/images/tour/invite-to-file/comment_a5f2172ee4e861c148d87c3f6e6930a5.png"})

(defn- steps
  "Original: PJi."
  [first-name inviter]
  [{:title (str "Welcome, " first-name "!")
    :body (str "Your teammate " inviter " wants you to collaborate on this board. Take a quick tour to get started.")
    :image (:intro images) :place :center}
   {:title "Shapes, lines, stickies, icons…"
    :body "The toolbar is where you’ll find objects and templates to create flowcharts, mind maps, wireframes, & more."
    :image (:toolbar images) :place :toolbar}
   {:title "Share feedback with your team"
    :body [:<> "Select an object to leave a comment, and use the " [:b "@"] " symbol to mention other teammates in your workspace."]
    :image (:comment images) :place :comments :last? true}])

(def ^:private width 360)

(defn- place-style
  "Where each step's card sits. Original: the steps' position classes (Vuj)."
  [place]
  (case place
    :toolbar {:left "88px" :top "120px"}
    :comments {:right "24px" :top "72px"}
    {:left (str "calc(50% - " (/ width 2) "px)") :top "18vh"}))

(defn tour-view
  "The open step of the tour. Original: RJi (with uJi)."
  []
  (when (= tour-id (<sub ::tour/active-tour-id))
    (let [step (<sub ::tour/current-step)
          me (<sub :account.state.user/user)
          first-name (or (not-empty (first (.split (str (:name me)) " "))) "there")
          inviter (or (not-empty (get-in me [:invite-data :inviter])) "")
          all (steps first-name inviter)
          {:keys [title body image place last?]} (get all step)]
      (when title
        [:div {:role :dialog :aria-label "Tour" :data-wc "invite-to-file-tour"
               :style (merge (place-style place)
                             {:position :fixed :z-index 2000 :width (str width "px") :border-radius "12px" :overflow :hidden
                              :background "var(--us-bg-base-4315fdef)" :color "var(--us-fg-base-3a2db074)"
                              :box-shadow "0 12px 40px rgba(15,18,21,.25)" :font-family "Dinsical,system-ui,sans-serif"
                              :font-size "14px" :line-height "20px"})}
         [:img {:src image :alt "" :style {:display :block :width "100%"}}]
         [:div {:style {:padding "16px"}}
          [:div {:style {:font-weight 700 :font-size "16px" :margin-bottom "6px"}} title]
          [:div body]
          [:div {:style {:display :flex :align-items :center :gap "8px" :margin-top "16px"}}
           [:span {:data-wc "tour-step" :style {:color "var(--us-fg-subtle-ec02c4a4)" :font-size "12px" :flex 1}}
            (str (inc step) " of " (count all))]
           (when-not last?
             [button/styled-button {:variant :secondary :size :s :data-wc "tour-close"
                                    :on-click #(flow/dispatch ::tour/skip-tour)}
              "Close"])
           (if last?
             [button/styled-button {:variant :primary :size :s :data-wc "tour-done"
                                    :on-click #(flow/dispatch ::tour/finish-tour)}
              "Get Started"]
             [button/styled-button {:variant :primary :size :s :data-wc "tour-next"
                                    :on-click #(flow/dispatch ::tour/increment-step)}
              "Next"])]]]))))
