(ns onboarding.tour.views
  "Where tours show: the active tour's card, and the check for a tour to
  start whenever a file opens. Original: j6h with i6h (the tour by id) and
  the show-eligible-tour-if-needed hook."
  (:require [account.state.user]
            [app.api :as api]
            [items.state.select]
            [onboarding.tour.invite-to-file :as invite-to-file]
            [onboarding.tour.state :as tour]
            [red.react :as react]
            [uni.flow :as flow :refer [<sub]]))

(defn- host* []
  (let [selected (<sub :items.state.select/item-id)
        user-loaded? (some? (<sub :account.state.user/user))]
    (react/use-effect
     (fn []
       (when (and selected user-loaded? (api/server-mode?))
         ;; After the file has drawn its toolbar.
         (let [t (js/setTimeout #(flow/dispatch ::tour/show-eligible-tour-if-needed) 800)]
           #(js/clearTimeout t))))
     #js [(str selected) user-loaded?])
    [invite-to-file/tour-view]))

(defn host [] [:f> host*])
