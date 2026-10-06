(ns items.views.content
  "An item pane's content: error states, the content wrapper, and
  content* by item type. Original: nBi/iBi/hBi/$fh (main.js:361418, 494114)."
  (:require [common.error-boundary :refer [error-boundary]]
            [app.pane.state :as pane]
            [app.pane.views :as pane-views]
            [items.model]
            [items.state :as items]
            [items.state.select :as select]
            [file.sidebar.views :as sidebar]
            [file.state.titlebar :as file-titlebar]
            [items.views.cmd :as cmd]
            [items.views.meta :as meta]
            [items.views.titlebar :as titlebar]
            [color-mode.state]
            [common.banner :as banner]
            [icon.state]
            [items.trash.state]
            [items.url]
            [clojure.string :as str]
            [items.icon.state]
            [reagent.dom.server :as server]
            [red.react :as react]
            [red.router]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defmulti error*
  "Full-pane message for an error key (:not-found, :item-deleted, …)."
  (fn [error & _] error))

;; TODO(server): the password required and forbidden error pages (jBi methods, main.js:512115,
;; 512322-512371): link passwords and the server's access refusal (the request-access page) have
;; no server action yet; a refused item shows the not-found page.
(defmethod error* :default [_ & _] nil)

(def ^:private error-image
  "Original: vQi."
  {:light "/s/images/placeholder-error-desert_8353dc66544a8f0de7c31568895e8cf6.png"
   :dark "/s/images/placeholder-error-desert-dark_ed5c5863384a78d0f4a96e5ed1493df3.png"})

(defn- message-page
  "Original: Kpg."
  [{:keys [icon-url message]}]
  [:div {:class (cx (css :user-select :none :flex 1 :display :flex :flex-direction :column :background-color (v :bg-canvas)
                         :color (v :fg-base) :position :relative :overflow :hidden)
                    (css :font-family "Dinsical,system-ui,sans-serif" :font-size "18px" :font-weight 400 :line-height 1
                         "us-b8feaae0")
                    (css :line-height :inherit :justify-content :center :align-items :center :padding-inline "20px"
                         :box-shadow "inset 0 2px 2px #00000014"))}
   (when icon-url [:img {:src icon-url :class (css :margin-bottom "20px")}])
   [:div {:class (css :text-align :center)} message]])

;; Original: jBi :item-deleted.
(defmethod error* :item-deleted [_ & _]
  [message-page {:icon-url (get error-image (<sub :color-mode.state/effective-color-mode) (:light error-image))
                 :message "This content was deleted."}])

(defn- error-layout
  "The frame of the not found and error pages. Original: oBi."
  [& children]
  [:div {:class "us-687a0a88 us-969368ba us-095ad1d2 us-4c8942f4 us-4b3942e6 us-68b53c54 us-4bff2973 us-14d2eb58"}
   [:div {:class "us-b8feaae0 us-e99d3d96 us-687a0a88 us-095ad1d2 us-53606eab us-568eba7c us-18c54492"}
    [:div {:class "us-095ad1d2 us-c028f38c"}
     (into [:div {:class "us-095ad1d2 us-4c8942f4 us-18c54492"}] children)]]])

(defn- reload! [^js e]
  (.preventDefault e)
  (.reload js/location))

(defn- error-bubble
  "The owl saying `message` and offering a reload. Original: pBi."
  [message]
  [error-layout
   [banner/callout {} message [:br] "Please try "
    [banner/text-link {:href "#" :on-click reload!} "reloading the app"] "."]])

;; Original: jBi :not-found.
(defmethod error* :not-found [_ & _]
  [error-layout
   [:div {:class "us-095ad1d2 us-4c8942f4 us-18c54492"}
    [:img {:src (get error-image (<sub :color-mode.state/effective-color-mode) (:light error-image))
           :class "us-5f0c97ae"}]
    [:div "Sorry, this page no longer exists."]]])

;; Original: jBi :uncaught-error, :sync/read-error, :sync/write-error and
;; :item-not-loaded-error.
(defmethod error* :uncaught-error [_ & _] [error-bubble "Sorry, there was an error displaying this content."])
(defmethod error* :sync/read-error [_ & _] [error-bubble "Sorry, there was an error loading this content."])
(defmethod error* :sync/write-error [_ & _] [error-bubble "Sorry, there was an error saving your changes."])
(defmethod error* :item-not-loaded-error [_ & _] [error-bubble "Sorry, the item wasn't loaded."])

(defn- error-page
  "An error page, with an empty titlebar. Original: kBi."
  [{:keys [error details]}]
  [:<> [error* error details] [titlebar/empty-titlebar]])

(defmulti content*
  "An item's main content, by item type."
  (fn [item & _] (:item-type item)))

(defmethod content* :default [item & _]
  (js/console.error (str "Item has an unrecognized item type: " (:item-type item)) (clj->js item))
  [error* :not-found])

(defmulti parent-content*
  "Chrome a parent draws around a child's content (e.g. a tabbed folder), by
  the parent's item type."
  (fn [{:keys [parent-id]} & _] (<sub ::items/item-f parent-id :item-type)))

(defmethod parent-content* :default [_ & children] (into [:<>] children))

(defmulti wrap-in-parent-content?
  (fn [{:keys [parent-id]}] (<sub ::items/item-f parent-id :item-type)))

(defmethod wrap-in-parent-content? :default [_] false)
(defmethod wrap-in-parent-content? :file [_] false)
;; Tabbed folders are :multipage items (multipage.views), which wrap their pages;
;; a folder's tabbed layout changes its type (folder.state.tabbed-layout).
(defmethod wrap-in-parent-content? :folder [_] false)

(def content-wrapper-class (str (gensym "content-wrapper")))

(defn content-wrapper
  "The pane's main region. Original: hBi."
  [& children]
  [:div {:class (cx content-wrapper-class (css :display :flex :flex 1 :position :relative :background-color (v :bg-canvas)))
         :role :main}
   (into [error-boundary {:context :item}] children)])

(defn item-content
  "Original: $fh."
  [item-id {:keys [wrap-content?] :as opts}]
  (when-let [item (<sub ::items/item item-id)]
    ;; JY (item-ids to keep loaded) and kEe (subscriptions) are the original's live sync: every
    ;; local item is loaded already, and there is nothing to subscribe to.
    (if wrap-content?
      [parent-content* {:item-id (:item-id item) :parent-id (:parent-id item)} [content* item opts]]
      [content* item opts])))

(def ^:private default-favicon "/s/images/boards-favicon.svg")

(defn- css-color
  "The color an icon color's CSS variable stands for (the page's own, as a favicon is outside it)."
  [color]
  (let [{:keys [color fill]} (icon.state/color-style color false)
        variable (some->> color (re-find #"var\((--[^)]+)\)") second)
        resolved (when variable (some-> (js/getComputedStyle js/document.body) (.getPropertyValue variable) str/trim not-empty))]
    (or resolved (when (not= "currentColor" fill) fill) "#444")))

(defn- favicon
  "Shows the item's icon as the page icon while its pane is active: the icon, 16 across, in the item's
  color, as an SVG; the page's own icon again once it isn't. Original: OBe/NBe
  (items.views.meta/favicon and favicon-color)."
  [item-id]
  (let [active? (not (false? (:active? (react/use-context pane-views/pane-context))))
        item (<sub ::items/item item-id)
        icon-name (when (and active? item) (meta/default-icon-name item))
        color (when item (items.icon.state/item-color item))
        ;; (An icon the library hasn't loaded, or doesn't have, shows nothing: the page's own stays.)
        svg (when icon-name
              (<sub :icon.state/rendered icon-name {:size 16 :deco :fill :color (css-color color)}))
        markup (some-> svg (update 1 assoc :xmlns "http://www.w3.org/2000/svg") server/render-to-static-markup)]
    (react/use-effect
     (fn []
       (when markup
         (when-let [link (js/document.querySelector "link[rel~='icon']")]
           (set! (.-type link) "image/svg+xml")
           (set! (.-href link) (str "data:image/svg+xml," (js/encodeURIComponent markup)))
           (fn []
             (set! (.-href link) default-favicon)))))
     #js [markup])
    nil))

(defn- pane-item-content
  "Original: iBi."
  [{:keys [item-id opts]}]
  (let [parent-id (<sub ::items/item-f item-id :parent-id)
        wrap? (wrap-in-parent-content? {:item-id item-id :parent-id parent-id})
        opts (assoc opts :wrap-content? wrap?)]
    ;; The pane overlay (CBh: drag previews of items being moved between panes), the item's modal
    ;; (FBe: password and access prompts, nzi: the password timeout) need sharing and accounts. The
    ;; shortcut of the file's Export (cBg) is bound by its titlebar button (file.titlebar.views).
    [:<>
     ^{:key "content"} [content-wrapper
                        [item-content item-id opts]
                        (when (<sub ::select/selected-item-id? item-id) [sidebar/sidebar])]
     (when-not (or wrap? (<sub ::file-titlebar/hide-titlebar?)) ^{:key "titlebar"} [titlebar/titlebar item-id])
     ^{:key "favicon"} [:f> favicon item-id]
     ^{:key "commands"} [cmd/commands item-id]]))

(defn pane-item
  "Original: nBi. Loading errors (:items.state.errors/item-loading-error)
  don't happen in the local library."
  [{:keys [item-id] :as pane}]
  (let [item (<sub ::items/item item-id)]
    (cond
      (<sub :items.trash.state/item-or-parent-deleted? item-id) [error-page {:error :item-deleted}]
      item [pane-item-content pane]
      :else [error-page {:error :item-not-loaded-error}])))

(defmethod pane-views/pane-content* :item [pane] [pane-item pane])

(defn- parent-to-show
  "The nearest parent of `item` worth showing: a folder-like item, the
  trash, a file, or a section. Original: RAi.
  (The original first prefers an embedding item, and skips parents that
  wrap their child's content; neither exists locally.)"
  [db item]
  (let [parent (flow/sub db ::items/item (:parent-id item))]
    (when (or (items.model/folder-like? parent)
              (contains? #{:trash :file :section} (:item-type parent)))
      parent)))

;; Original: the :item go-to-parent method (main.js:512282).
(defmethod pane/go-to-parent :item [db {:keys [item-id]}]
  (if-let [parent (parent-to-show db (flow/sub db ::items/item item-id))]
    (flow/dispatch-next db :red.router/go (flow/sub db :items.url/labeled-route parent))
    db))
