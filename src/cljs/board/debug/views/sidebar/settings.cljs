(ns board.debug.views.sidebar.settings
  "The debug sidebar's Settings tab: the developer's local config (debug.config, \"UNICONF\" in
  localStorage), switched by checkboxes, and a few things to clear. The parts the settings switch
  read them when they start, so a change shows after a reload.
  The original's tab has more sections for the vendor's own parts (event logging, instrumentation,
  releases, tours, announcements, the agent chat and template sidebars, the daily digest email);
  this app has none of those, so the tab keeps the sections whose parts it does have: the pane
  overlay, the canvas debugging, the debug sidebar itself and the emoji skin tone.
  Original: board.debug.views.sidebar.settings (fuh with its sections Logging, Pane, Canvas, History,
  Email, Print, Instrumentation, … Emoji; main.js:327678-327800)."
  (:require [board.debug.views.sidebar.components :as c]
            [common.reactions.state.emoji]
            [debug.config :as config]
            [reagent.core :as r]
            [uni.flow :as flow]))

(defn- setting
  "A checkbox on the local config at `path`."
  [path label]
  (r/with-let [on? (r/atom (boolean (config/config-get path)))]
    [c/checkbox {:on? @on?
                 :on-change (fn [v] (reset! on? v) (config/set-config! path (when v true)))}
     label]))

(defn settings-tab
  "Original: fuh."
  []
  [:div
   [:div {:style {:padding "8px 12px" :color c/fg-subtle :font-size "12px"}}
    "Changes require a reload to take effect"]
   [c/section "Debug sidebar"
    [setting [:debug?] "Keep the debug sidebar available (no feature needed)"]]
   [c/section "Pane"
    [setting [:pane :debug?] "Show pane debug info"]]
   [c/section "Canvas"
    [setting [:canvas :highlight-sprite-updates?] "Highlight sprite updates"]
    [setting [:canvas :outline-active-tiles?] "Outline active tiles"]]
   [c/section "Emoji"
    [c/button {:on-click #(flow/dispatch :common.reactions.state.emoji/set-skin-tone nil)} "Clear skin-tone preference"]]])
