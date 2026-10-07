(ns desktop.links.state
  "Opening a server's links in the desktop app (\"Open in desktop app?\").
  Original: desktop.links.state and account.state.desktop/link-preference
  (main.js:233270-233305, 235035-235072, 237150-237215).

  - The desktop app opens a server in a window of its own; there the page
    knows it's the desktop app (its user agent says BoardsDesktop) and marks
    the account as having it (user data :installed-desktop-app).
  - In a browser, a link to a board or the inbox opened from elsewhere (not a
    page of the same server) then asks \"Open in desktop app?\" (Open in app,
    Dismiss, Remember choice). Open in app goes to
    `boards://open?url=<this address>`, which the operating system hands to the
    desktop app (desktop/main.cjs registers the boards: protocol).
  - Remember choice keeps :always or :never in this browser (localStorage,
    as the original's whOpenLinksInDesktop): with :always the link opens in
    the app at once (within 30 s of loading the page)."
  (:require [account.state.user]
            [clojure.string :as str]
            [uni.flow :as flow]))

(def ^:private storage-key "boardsOpenLinksInDesktop")

(defn desktop-app?
  "Whether this page runs in the desktop app (a server's window there)."
  []
  (and (exists? js/navigator) (str/includes? (str (.-userAgent js/navigator)) "BoardsDesktop/")))

(defn update-root [db f & args] (update db ::root #(apply f % args)))
(flow/reg-event ::update-root update-root)
(flow/reg-sub ::root ::root)

(flow/reg-sub ::installed-desktop-app? (fn [db] (boolean (get-in db [:user :data :installed-desktop-app]))))

(defn set-installed-desktop-app
  "Original: xzd."
  [db installed?]
  (if (not= (boolean installed?) (boolean (get-in db [:user :data :installed-desktop-app])))
    (account.state.user/update-user-data db [:installed-desktop-app] (boolean installed?))
    db))

(flow/reg-event ::set-installed-desktop-app set-installed-desktop-app)

(defn link-preference
  "This browser's choice: :always, :never or :ask. Original: qzd."
  []
  (case (try (js/localStorage.getItem storage-key) (catch :default _ nil))
    "true" :always
    "false" :never
    :ask))

(defn set-link-preference
  "Original: account.state.desktop/set-link-preference (szd)."
  [db preference]
  (try
    (case preference
      :always (js/localStorage.setItem storage-key "true")
      :never (js/localStorage.setItem storage-key "false")
      (js/localStorage.removeItem storage-key))
    (catch :default _ nil))
  (update-root db assoc :link-preference preference))

(flow/reg-event ::set-link-preference set-link-preference)

(flow/reg-sub ::can-show-open-in-desktop-popup? :can-show-open-in-desktop-popup? [::root])
(flow/reg-sub ::show-open-in-desktop-popup? boolean [::can-show-open-in-desktop-popup?])

(defn set-can-show-open-in-desktop-popup [db show?]
  (if show? (update-root db assoc :can-show-open-in-desktop-popup? true) (update-root db dissoc :can-show-open-in-desktop-popup?)))
(flow/reg-event ::set-can-show-open-in-desktop-popup set-can-show-open-in-desktop-popup)

(defn dismiss-popup
  "Closes the popup, remembering `preference` when given. Original: Gzd."
  [db preference]
  (cond-> (set-can-show-open-in-desktop-popup db false)
    preference (set-link-preference preference)))

(flow/reg-event ::dismiss-popup dismiss-popup)

(flow/reg-sub ::opened-in-desktop? :opened-in-desktop? [::root])
(defn set-opened-in-desktop [db opened?]
  (if opened? (update-root db assoc :opened-in-desktop? true) (update-root db dissoc :opened-in-desktop?)))
(flow/reg-event ::set-opened-in-desktop set-opened-in-desktop)

(defn desktop-url
  "The boards: address that opens `url` (http or https) in the desktop app."
  [url]
  (str "boards://open?url=" (js/encodeURIComponent url)))

(defn link-worth-opening?
  "A board, a doc or the inbox: what the original offered to open in the
  app (not a server's own pages)."
  [route]
  (contains? #{:items.routes/->item :items.routes/->item-with-workspace-key
               :notifications.routes/->inbox :notifications.routes/->notification}
             (first route)))
