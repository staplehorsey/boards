(ns ai.chat.state
  "The AI chat sidebar. Out of scope locally (no AI service): it is never
  available, so it takes no width. Subs used by the layout are kept."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::resizing? ::resizing?)
(flow/reg-sub ::available? (constantly false))
(flow/reg-sub ::current-sidebar-width
              (fn [{:keys [available? open? fullscreen? sidebar-width]}]
                (if (and available? open? (not fullscreen?)) sidebar-width 0))
              {:available? [::available?] :open? [::open?] :fullscreen? [::fullscreen?] :sidebar-width [::sidebar-width]})
(flow/reg-sub ::open? (constantly false))
(flow/reg-sub ::fullscreen? (constantly false))
(flow/reg-sub ::sidebar-width (constantly 400))
