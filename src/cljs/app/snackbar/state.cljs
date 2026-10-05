(ns app.snackbar.state
  "Queued snackbar notifications; the first is shown. Each snackbar is a map of
  :title, :description, :icon, :icon-color, :button-text, :on-click and
  :duration (ms, :long, or :infinite)."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::root (fn [db] (::root db)))

(defn- update-root
  "Original: hfb."
  [db f & args]
  (update db ::root #(apply f % args)))

(flow/reg-event ::update-root update-root)

(flow/reg-sub ::current-snackbar (fn [root] (peek (:queue root))) [::root])

;; Pending timers that move to the next snackbar (the original's dispatch-later
;; registry, keyed by the event). Original: Rr and hu.
(defonce ^:private next-timers (atom #{}))

(defn cancel-next!
  "Cancels a scheduled move to the next snackbar. Original: hu with iu."
  []
  (doseq [t @next-timers] (js/clearTimeout t))
  (reset! next-timers #{}))

(defn show-next-later!
  "Moves to the next snackbar after `ms`. Original: Rr with iu."
  [ms]
  (let [t (volatile! nil)]
    (vreset! t (js/setTimeout (fn []
                                (swap! next-timers disj @t)
                                (flow/dispatch ::show-next-snackbar))
                              ms))
    (swap! next-timers conj @t)))

(defn- show-next-snackbar
  "Original: iu."
  [db]
  (cancel-next!)
  (update-root db update :queue pop))

(flow/reg-event ::show-next-snackbar show-next-snackbar)

(flow/reg-event ::clear-snackbar
  (fn [db]
    (cancel-next!)
    (update-root db update :queue empty)))

(defn dismiss!
  "Shows the next snackbar now. Original: gfb."
  []
  (cancel-next!)
  (flow/dispatch ::show-next-snackbar))

(defn- with-defaults
  "Original: kfb."
  [snackbar]
  (-> (cond-> snackbar (not (:id snackbar)) (assoc :id (random-uuid)))
      (update :duration (fn [d] (case d :long 2750 :infinite nil (or d 1500))))))

(defn show-snackbar
  "Queues a snackbar. One with the shown snackbar's :id replaces it; a shown
  snackbar without a duration gives way to the new one. Original: $W.nu."
  [db {:keys [id] :as snackbar}]
  (let [queue (or (:queue (::root db)) #queue [])
        replace? (and id (= id (:id (peek queue))))]
    (when replace? (cancel-next!))
    (update-root db update :queue
                 (fn [queue]
                   (let [queue (or queue #queue [])
                         queue (if replace?
                                 (pop queue)
                                 (let [shown (peek queue)]
                                   (if (and shown (nil? (:duration shown))) (pop queue) queue)))]
                     (conj queue (with-defaults snackbar)))))))

(flow/reg-event ::show-snackbar show-snackbar)

(defn show-success
  "Original: $W.qu."
  [db snackbar]
  (show-snackbar db (merge {:duration :long :icon :check-square-outline-20 :icon-color "oklch(73% 0.108778 184)"}
                           snackbar)))

(defn show-warning
  "Original: $W.ru."
  [db snackbar]
  (show-snackbar db (merge {:duration :long :icon :alert-triangle-20 :icon-color "oklch(82% 0.120965 70)"} snackbar)))

(defn show-error
  "Original: $W.su."
  [db snackbar]
  (show-snackbar db (merge {:duration :long :icon :alert-triangle-20 :icon-color "oklch(70% 0.1776 16)"} snackbar)))

(flow/reg-event ::show-success show-success)
(flow/reg-event ::show-warning show-warning)
(flow/reg-event ::show-error show-error)

(flow/reg-event ::show-preset
  (fn [db preset snackbar]
    (case preset :warning (show-warning db snackbar) :error (show-error db snackbar) :success (show-success db snackbar))))

;; Snackbars that ?alert=… in the URL shows at boot. Original: ofb.
(def ^:private boot-snackbars
  (let [ok {:icon :check-square-outline-20 :icon-color "oklch(73% 0.108778 184)" :duration 5000}]
    {:contact-us-success (assoc ok :title "Your email has been confirmed!")
     :contact-us-error {:icon :alert-triangle-20 :icon-color "oklch(70% 0.1776 16)"
                        :title "Sorry, your email wasn’t sent for some reason." :duration 5000}
     :verify-email-success (assoc ok :title "Your email has been confirmed!")
     :workspace-joined (assoc ok :title "You have joined this shared workspace!")}))

(flow/reg-event ::show-on-boot-snackbar
  (fn [db]
    (if-let [snackbar (some->> (.get (js/URLSearchParams. js/window.location.search) "alert") keyword (get boot-snackbars))]
      (show-snackbar db snackbar)
      db)))
