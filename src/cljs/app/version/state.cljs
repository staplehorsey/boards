(ns app.version.state
  "A newer Boards on the server than the one open: the update popup (Boards
  is ready to update, Click to refresh) until it's dismissed. The server
  says its version with every answer (x-boards-version, app.api).
  Original: app.version.state (lgb, ngb, oqb, sgb, tgb, Agb;
  main.js:186650-186690, 424475-424523)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::root ::root)

(flow/reg-event ::update-root
                ;; Original: ngb.
                (fn [db f & args] (apply update db ::root f args)))

(flow/reg-event ::set-new-version-available
                ;; Original: oqb.
                (fn [db version]
                  (update db ::root assoc :new-version-available? true :version version)))

(flow/reg-event ::set-client-too-old
                ;; This client is older than the server works with (app.version/compatibility):
                ;; the popup asks to reload and can't be dismissed.
                (fn [db version]
                  (update db ::root assoc :new-version-available? true :client-too-old? true :version version)))

(flow/reg-sub ::client-too-old? :client-too-old? [::root])

(flow/reg-event ::dismiss-new-version-popup
                ;; Original: sgb.
                (fn [db] (assoc-in db [::root :new-version-popup-dismissed?] true)))

(flow/reg-event ::undismiss-new-version-popup
                ;; Original: tgb.
                (fn [db] (update db ::root dissoc :new-version-popup-dismissed?)))

(flow/reg-sub ::show-new-version-popup?
              ;; Original: Agb.
              (fn [{:keys [new-version-available? new-version-popup-dismissed? client-too-old?]}]
                (boolean (or client-too-old? (and new-version-available? (not new-version-popup-dismissed?)))))
              [::root])
