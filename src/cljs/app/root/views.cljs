(ns app.root.views
  "The application root. Original: VXa mount, Vre (error boundary), Qre (shell),
  Mqe (root view switch) — main.js:488016, 244039, 244035, 243877."
  (:require [common.loader :as loader]
            [app.keyboard.views :as keyboard]
            [app.root.state :as root]
            [app.commands :as commands]
            [board.actionbar.views :as actionbar]
            [command.state]
            [common.tooltip :as tooltip]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]
            [workspace.settings.views :as settings]))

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
      ;; TODO(port): cDe (subscription/billing banners) renders nothing locally.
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

;; TODO(port): shell pieces that render no DOM at boot but register behavior:
;; ine (color-mode cookie), Ike/Hke (account), page title,
;; Fce, ghe, RDe, lGe, eRd (window blur).
(defn- shell []
  [:<>
   [main-view]
   [keyboard/mode-bindings]
   [commands/app-commands]
   [modals {}]
   [prefocus]
   [settings/settings-layer]])

(def ^:private app-error-boundary
  (r/create-class
   {:display-name "app-error-boundary"
    :get-initial-state (fn [] #js {:renderError nil})
    :get-derived-state-from-error (fn [e] #js {:renderError e})
    :component-did-catch (fn [_ e info] (js/console.error "Render error" e info))
    ;; TODO(port): Qre's error branch (Wqe "technical issue" page).
    :render (fn [^js this] (when-not (.. this -state -renderError) [shell]))}))

(defn root
  "Mounted into #root."
  []
  [:div {:class (css :display :flex :flex-direction :column :flex-grow 1 "&>*" {:flex-grow 1})}
   [app-error-boundary]])
