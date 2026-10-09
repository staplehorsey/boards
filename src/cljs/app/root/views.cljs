(ns app.root.views
  "The application root. Original: VXa mount, Vre (error boundary), Qre (shell),
  Mqe (root view switch) — main.js:488016, 244039, 244035, 243877."
  (:require [clojure.string :as str]
            [common.loader :as loader]
            [items.model]
            [items.state.select]
            [red.react :as react]
            [app.keyboard.views :as keyboard]
            [color-mode.views]
            [app.root.state :as root]
            [app.commands :as commands]
            [board.actionbar.views :as actionbar]
            [command.state]
            [common.banner :as banner]
            [common.tooltip :as tooltip]
            [editor.ref.preview.views :as ref-preview]
            [items.removed.views :as removed]
            [onboarding.tour.views :as tours]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]
            [workspace.settings.views :as settings]
            [app.api]
            [app.views.session-notice :as session-notice]))

(defn- set-full-window!
  "Pins <html> and <body> to the window (the app scrolls inside panes)."
  [on?]
  (doseq [el [js/document.documentElement js/document.body]]
    (.toggle (.-classList el) (css :width "100%" :height "100%" :position :fixed :top 0 :left 0 "us-a02f7c26") on?)))

(defonce ^:private _full-window (set-full-window! true))

(defmulti root-view
  "The view for a root view id (e.g. the pane layout), given its args."
  (fn [view-id & _] view-id))
(defmethod root-view :default [_ & _] nil)

(defn- loading
  "Shown before a root view is chosen. Original: $W.oRd."
  []
  [loader/page {}])

(defn- main-view []
  (let [view-id (flow/<sub ::root/root-view-id)
        args (flow/<sub ::root/root-view-args)]
    (if view-id
      ;; cDe (subscription/billing banners) renders nothing locally: no plan, no billing.
      (into [root-view view-id] args)
      ^{:key "loading"} [loading])))

(defn- prefocus
  "An offscreen input focused to take focus away from editors without scrolling."
  []
  [:input {:type :text :id "prefocus" :auto-capitalize :off :auto-correct :off :auto-complete :off
           :spell-check false :tab-index -1
           :class (css :position :absolute :top "-100px" :left "-100px" :width 0 :height 0)}])

(defmulti modal-view*
  "The view of an open modal, by its id. Original: app.root.views/modal-view* ($W.DX)."
  (fn [modal-id & _] modal-id))
(defmethod modal-view* :default [_ & _] nil)

(defn- modal
  "Original: Qqe."
  [{:keys [modal-view-id class style]}]
  (r/with-let [_ (tooltip/hide!)]
    [:div {:class (cx (css :position :absolute :top 0 :left 0 :width "100%" :height "100%" :z-index 1000) class)
           :style style}
     ^{:key modal-view-id} [modal-view* modal-view-id (flow/<sub ::root/modal-view-args)]
     (when (and (some? modal-view-id) (not= :command.state/cmd-menu modal-view-id))
       [actionbar/modal-help {:class (css :z-index 1001)}])]))

(defn- modals
  "The shown modal. Original: Rqe."
  [{:keys [class style]}]
  (when-let [id (flow/<sub ::root/modal-view-id)]
    ^{:key id} [modal {:modal-view-id id :class class :style style}]))

;; The shell's other pieces render no DOM and only register behavior the local app has no use for:
;; Ike/Hke (account sessions), Fce, ghe, RDe, lGe (hosted services) and
;; eRd (window blur tracking for presence).
(defn- page-title
  "The browser tab's title: the open item's name, else \"Boards\". Original: Gqd with
  E0a (set the title) and Tqe (what it is); the page-title-prefix meta tag is for hosted builds."
  []
  (let [item (flow/<sub :items.state.select/item)
        title (let [label (some-> item items.model/item-label str/trim)]
                (if (seq label) label "Boards"))]
    (react/use-effect (fn [] (set! js/document.title title) js/undefined) #js [title])
    nil))

(defn- shell []
  [:<>
   [:f> page-title]
   ;; ine: <html>'s theme class follows the color mode in effect.
   [color-mode.views/theme-root]
   [main-view]
   [keyboard/mode-bindings]
   [commands/app-commands]
   [modals {}]
   [ref-preview/card]
   [removed/panel]
   [tours/host]
   [prefocus]
   [settings/settings-layer]
   ;; With a server: the SSO session notice (Cme).
   (when (app.api/server-mode?) [session-notice/session-notice])
   ;; With a server: the update popup (tde) after the server was upgraded.
   (when (app.api/server-mode?) [session-notice/update-notice])
   ;; With a server: the bar of a workspace whose trial or subscription lapsed.
   (when (app.api/server-mode?) [session-notice/plan-notice])])

(defn- technical-issue
  "What Qre shows once rendering has failed. Original: Wqe (the status page
  link of its maintenance variant, and the reload loop guard, need the server)."
  []
  [:div {:class "us-4286499f us-b8feaae0 us-e99d3d96 us-095ad1d2 us-53606eab us-18c54492 us-ccffd7a3 us-68b53c54"}
   [banner/callout {} "Sorry, there's a technical issue. " [:br] "Please try "
    [banner/text-link {:href "#" :on-click (fn [^js e] (.preventDefault e) (.reload js/location))} "reloading the app"] "."]])

(def ^:private app-error-boundary
  (r/create-class
   {:display-name "app-error-boundary"
    :get-initial-state (fn [] #js {:renderError nil})
    :get-derived-state-from-error (fn [e] #js {:renderError e})
    :component-did-catch (fn [_ e info] (js/console.error "Render error" e info))
    :render (fn [^js this] (if (.. this -state -renderError) [technical-issue] [shell]))}))

(defn root
  "Mounted into #root."
  []
  [:div {:class (css :display :flex :flex-direction :column :flex-grow 1 "&>*" {:flex-grow 1})}
   [app-error-boundary]])
