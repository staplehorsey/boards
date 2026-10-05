(ns command.cmd.help
  "The help commands' events: they open pages of the Boards site in a new tab.
  Original: command.cmd.help (main.js:243330-243341, 462410-462413)."
  (:require [account.userevent.state :as userevent]
            [common.shortcut :as shortcut]
            [uni.flow :as flow]))

(defn- open-url!
  "Original: Lr."
  [url]
  (try (js/window.open url "_blank" "noopener,noreferrer")
       (catch :default e (js/console.warn "Cannot open URL" url e))))

(def ^:private releases-url "Original: Lge." "https://legacy.invalid/releases")

(def ^:private windows? (boolean (re-find #"Win" (.-platform js/navigator))))
(def ^:private linux? (boolean (re-find #"Linux" (.-platform js/navigator))))

(def ^:private download-url
  "Original: bhe."
  (cond shortcut/mac? "https://legacy.invalid/mac/installer/universal"
        windows? "https://legacy.invalid/windows/installer/universal"
        :else "https://legacy.invalid/download"))

(def download-title
  "Original: che."
  (cond shortcut/mac? "Download macOS app"
        windows? "Download Windows app"
        linux? "Download Linux app"
        :else "Download desktop app"))

(flow/reg-event ::open-help-url (fn [db url] (open-url! url) db))

(flow/reg-event ::open-product-updates
                (fn [db]
                  (open-url! releases-url)
                  (userevent/track db :product-updates-interact {:name :open-updates-page})))

(flow/reg-event ::open-download-desktop-app
                (fn [db]
                  (open-url! download-url)
                  (userevent/track db :help-menu {:type :open-download-desktop :source :command-palette})))
