(ns board.embed.state
  "Embed mode: the app inside an iframe on another site, opened by the
  Embed… code. The code's address (/embed/<link token>?color-mode=…) goes
  through the server, which lets an anonymous visitor in by the link and
  opens /?item=<id>&embed=1 with the code's options: the color mode, the
  viewport to show (vw, items.url.opts) and presentation. The app's chrome
  (navbar, titlebar, toolbar, actionbar) hides. Original: board.embed.state
  (hide-in-embed-mode) and board.views.embed."
  (:require [board.actionbar.state]
            [board.present.primary.state]
            [board.toolbar.api]
            [board.viewport.state :as viewport]
            [file.state.titlebar]
            [items.url.opts :as opts]
            [navbar.api]
            [uni.flow :as flow]))

(defn- read-params!
  "The embed options of the page's address. They stay in it: a reload in the
  frame stays an embed (the server lets only embed pages be framed by other
  sites, visitors.rs)."
  []
  (let [params (js/URLSearchParams. js/location.search)]
    (when (= "1" (.get params "embed"))
      {:color-mode (some-> (.get params "color-mode") keyword)
       :presentation? (= "1" (.get params "presentation"))
       :vw (.get params "vw")})))

(defonce ^{:doc "The embed options this page was opened with, nil outside embed mode."}
  params (read-params!))

(def ^:private color-modes {:light :light :dark :dark :system :system})

(defn init
  "`db` in embed mode when the page was opened as an embed, showing board
  `item-id`: the code's color mode (for this page only), and the viewport it
  was cropped to."
  [db item-id]
  (if-let [{:keys [color-mode vw]} params]
    (cond-> (assoc db ::embed params)
      (color-modes color-mode) (assoc-in [:user :data :settings :color-mode] (color-modes color-mode))
      (and item-id (seq vw)) (viewport/set-linked-view item-id (:vw (opts/decode vw)))
      (:presentation? params) (flow/dispatch-delayed 800 :board.present.primary.state/start-presenting :no-fullscreen? true))
    db))

(defn embed? [db] (some? (::embed db)))

(flow/reg-sub ::embed? embed?)

;; In embed mode the app's chrome hides. Original: hide-in-embed-mode, an input of these.
(doseq [sub [:file.state.titlebar/hide-titlebar? :navbar.api/force-hide-navbar?
             :board.toolbar.api/force-hide-toolbar? :board.actionbar.state/force-hide-actionbar?]]
  (flow/reg-multi-sub-input sub ::hide-in-embed-mode [::embed?]))
