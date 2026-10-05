(ns app.root.views
  "The application root. Original: VXa mount, Vre (error boundary), Qre (shell),
  Mqe (root view switch) — main.js:488016, 244039, 244035, 243877."
  (:require [app.keyboard.views :as keyboard]
            [app.root.state :as root]
            [reagent.core :as r]
            [uni.core :refer [css]]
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

;; TODO(port): the loading view (oRd) shown before a root view is chosen.
(defn- loading [] nil)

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

;; TODO(port): shell pieces that render no DOM at boot but register behavior:
;; ine (color-mode cookie), Ike/Hke (account), page title,
;; Nre (command menu), Rqe (modals), Fce, ghe, RDe, lGe, eRd (window blur).
(defn- shell []
  [:<>
   [main-view]
   [keyboard/mode-bindings]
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
