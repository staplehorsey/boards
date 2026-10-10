(ns app.pane.layout.views
  "The pane layout root view: the frame with the navbar and the panes.
  Original: DCg, Wzh, ACg, HAg (main.js:305143, 488155, 305087, 304140)."
  (:require [ai.chat.state]
            [ai.chat.views :as ai-chat]
            [app.pane.layout.state :as layout]
            [app.pane.views :as pane]
            [app.root.frame :as frame]
            [app.root.state]
            [app.root.views :as root]
            [board.debug.views.sidebar :as debug-sidebar]
            [clojure.string]
            [debug.sidebar.state]
            [items.model]
            [items.sync.state]
            [items.url]
            [navbar.state]
            [navbar.views :as navbar]
            [notifications.views :as notifications]
            [red.platform]
            [red.props :as props]
            [red.react :as react]
            [red.router]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(defonce layout-context (react/create-context "pane-layout" nil))

(defn- padding-transition []
  (->> [(when (flow/<sub :navbar.state/animate-navbar?) "padding-left 200ms")
        (when-not (flow/<sub :ai.chat.state/resizing?) "padding-right 200ms")]
       (remove nil?)
       (clojure.string/join ", ")
       not-empty))

(defn- sync-status
  "A hidden field end-to-end tests read to wait for saves."
  []
  [:input {:id "sync-status" :class (css :display :none) :read-only true
           :value (if (flow/<sub :items.sync.state/any-sync-out-in-progress?) "syncing" "idle")}])

(defn layout-frame
  "The frame with the navbar on the left; content is padded to make room."
  [& args]
  (let [[{:keys [style]} children] (props/split-props args)]
    [frame/frame {:class (css :overflow :hidden)
                  :style (merge {:padding-left (when (flow/<sub :navbar.state/pad-content?) (flow/<sub :navbar.state/navbar-offset-x))
                                 :padding-right (+ (flow/<sub :ai.chat.state/current-sidebar-width)
                                                   (flow/<sub :debug.sidebar.state/current-sidebar-width))
                                 :transition (padding-transition)}
                                style)}
     [navbar/navbar-and-toggle]
     [navbar/toggle-shortcut]
     [navbar/toggle-command]
     ;; Dyh mounts the search popup (Fue); here the titlebar's search button mounts it (search.views).
     ;; AAg (the image lightbox, app.lightbox.state/expand-image) is opened by expanding an image in
     ;; comments.
     [sync-status]
     ;; The AI chat sidebar (Rog), on the right while it is open.
     [ai-chat/sidebar]
     ;; The debug sidebar (staff and developers; board.debug.views.sidebar), beside it.
     [debug-sidebar/sidebar]
     [:div {:class (css :display :flex :flex-direction :column :flex 1 :position :relative :background-color (v :bg-canvas))}
      (into [:<>] children)]]))

(defn- panes []
  (let [layout-active? (contains? #{::layout/pane-layout :inbox} (flow/<sub :app.root.state/root-view-id))
        active (flow/<sub ::layout/active-pane)]
    [:div {:class (css :display :flex :flex 1 :min-width 0)}
     (doall
      (for [p (remove nil? (vals (flow/<sub ::layout/panes-by-slot)))
            :let [active? (and layout-active? (= (:pane-id p) (:pane-id active)))]]
        ^{:key (:pane-id p)}
        [:div {:class (cx (if active? (css :display :flex) (css :display :none)) (css :flex 1 :min-width 0))
               :inert (when-not active? "")
               :data-pane-inactive (when-not active? "")}
         [pane/pane p {:active? active?}]]))]))

(defn- url-slug-updater*
  "A second after the active item's title (or workspace) changes, rewrites
  the URL's slug to match, if the URL is the item's. Original: HAg."
  []
  (let [item (flow/<sub ::layout/active-item)
        slug (some-> item items.model/item-slug)
        route (flow/<sub :items.url/labeled-route item)
        shown (react/use-ref nil)]
    ;; Opening another item (made, or picked) puts its address in the bar, as a new history
    ;; entry; the item the app starts on keeps the address it was opened at, and an item
    ;; the address names already (Back, a link) keeps it. Original: the router's navigation
    ;; to the item's route (:red.router/go).
    (react/use-effect
     (fn []
       (let [prev (.-current shown)]
         (set! (.-current shown) (:item-id item))
         (when (and prev item (not= prev (:item-id item))
                    (not= (items.model/short-id (:item-id item))
                          (items.url/short-id-from-slug (last (clojure.string/split js/location.pathname #"/")))))
           (when-let [path (red.router/path route)]
             ;; (The query stays: a parity run's ?parity, which a reload needs.)
             (try (js/history.pushState nil "" (str path js/location.search))
                  (catch :default e (js/console.error "Unable to show the item's url." path e))))))
       js/undefined)
     #js [(:item-id item)])
    (react/use-effect
     (fn []
       (let [timer (js/setTimeout
                    (fn []
                      (when (and slug (= (items.model/short-id (:item-id item))
                                         (items.url/short-id-from-slug (last (clojure.string/split js/location.pathname #"/")))))
                        (let [path (red.router/path route)]
                          (when (and path (not= path js/location.pathname))
                            (try (js/history.replaceState (.-state js/history) nil (str path js/location.search))
                                 (catch :default e (js/console.error "Unable to update item slug for url." path e)))))))
                    1000)]
         #(js/clearTimeout timer)))
     #js [(:item-id item) slug route])
    nil))

(defn- url-slug-updater [] [:f> url-slug-updater*])

(defn- locked-or-content [& children]
  ;; Original CCg: shows a lock screen for locked workspaces (never locally).
  (into [:span {:class (css :display :contents)}] children))

(defn pane-layout []
  (let [view-id (flow/<sub :app.root.state/root-view-id)
        active? (contains? #{::layout/pane-layout :inbox} view-id)
        context (react/use-memo (fn [] {:active? active?}) #js [active?])]
    [react/provider {:context layout-context :value context}
     [layout-frame {}
      [locked-or-content [url-slug-updater]
       ;; The inbox's notifications stand beside the panes. Original: the :inbox root view (xIi).
       (if (= :inbox view-id)
         [notifications/inbox-layout [panes]]
         [panes])]]]))

(defmethod root/root-view ::layout/pane-layout [_ & _] [:f> pane-layout])
(defmethod root/root-view :inbox [_ & _] [:f> pane-layout])
