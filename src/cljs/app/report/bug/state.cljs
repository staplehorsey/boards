(ns app.report.bug.state
  "Reporting an issue (a bug): a description and the support access
  checkbox, sent with a snapshot of the app's state. Opening the modal
  captures the state (the db, the last events and the URL); Submit asks
  where to upload it (account.presign-bug-report), uploads it gzipped with
  progress, then sends the report (account.notify-bug-report).
  Original: app.report.bug.state (main.js:205185-205402)."
  (:require [account.state.user]
            [account.userevent.state :as userevent]
            [app.api :as api]
            [app.root.state :as root]
            [app.version :as version]
            [icon.state]
            [red.router]
            [workspace.state.get]
            [uni.flow :as flow]))

;; The last 20 dispatched events, for the report. Original: F1a.
(defonce ^:private recent-events (atom []))

(defonce ^:private _listen
  (swap! flow/dispatch-listeners conj
         (fn [id] (swap! recent-events #(conj (if (< (count %) 20) % (subvec % 1)) id)))))

;; The state captured when the modal opened. Original: uec.
(defonce ^:private captured (atom nil))
;; The upload in flight (an XMLHttpRequest). Original: Dec.
(defonce ^:private upload (atom nil))

(def ^:private form-path [::form-values])

(flow/reg-sub ::form-values (fn [db] (get-in db form-path)))
(flow/reg-sub ::description :description [::form-values])
(flow/reg-sub ::allow-support-access? :allow-support-access? [::form-values])
(flow/reg-sub ::error :error [::form-values])

(flow/reg-event ::set-description
                ;; Original: qec.
                (fn [db description] (assoc-in db (conj form-path :description) description)))

(flow/reg-event ::set-allow-support-access
                (fn [db on?] (assoc-in db (conj form-path :allow-support-access?) on?)))

(defn- set-error [db message] (assoc-in db (conj form-path :error) message))

(defn set-progress
  "Original: Gec."
  [db progress]
  (assoc db ::progress progress))

(flow/reg-event ::set-progress set-progress)

(flow/reg-event ::update-upload-progress
                ;; Original: Hec (never goes back).
                (fn [db progress]
                  (if-let [p (::progress db)] (set-progress db (max p progress)) db)))

(flow/reg-sub ::progress ::progress)

(defn- capture!
  "Original: vec."
  [db]
  (reset! captured {:db db :events @recent-events :url (.-href js/location)})
  db)

(defn- report-state
  "The captured state with what the report adds, without what can't be
  read back (the router and the icon index). Original: zec."
  [{:keys [db] :as state} current-db]
  (-> state
      (assoc :description (flow/sub current-db ::description)
             :user-id (flow/sub current-db :account.state.user/user-id)
             :created (js/Date.)
             :user-agent (.-userAgent js/navigator)
             :app-version (str version/version (when (seq version/build) (str " (" version/build ")"))))
      (assoc :db (dissoc db ::flow/dispatch-next :red.router/router :red.router/routes-internal :icon.state/root))))

(flow/reg-event ::close
                ;; Original: Kec.
                (fn [db]
                  (reset! captured nil)
                  (some-> @upload .abort)
                  (reset! upload nil)
                  (set-progress (root/close-modal db) nil)))

(flow/reg-event ::download-state
                ;; The state a report would send, as a file. Original: Pec.
                (fn [db]
                  (capture! db)
                  (let [url (js/URL.createObjectURL (js/Blob. #js [(pr-str (report-state @captured db))] #js {:type "application/edn"}))
                        a (js/document.createElement "a")]
                    (set! (.-href a) url)
                    (set! (.-download a) "bug-report-state.edn")
                    (.click a))
                  db))

(flow/reg-event ::upload-failed
                ;; Original: Qec.
                (fn [db reply]
                  (js/console.warn "Bug report state upload failed" (clj->js reply))
                  ;; Too many reports (429) says so; anything else is the original's message.
                  (-> (set-progress db nil)
                      (set-error (or (when (= 429 (:status reply)) (some-> reply :body :message))
                                     "Sorry, the issue couldn't be submitted.")))))

(flow/reg-event ::finished
                ;; Original: Nec.
                (fn [db _reply]
                  (-> (set-progress db 1)
                      (userevent/track :help-menu {:type :submit-bug-report}))))

(defn- workspace-context []
  {:page-url (.-href js/location) :user-agent (.-userAgent js/navigator) :app-version (str version/version (when (seq version/build) (str " (" version/build ")")))})

(flow/reg-event ::notify
                ;; Original: Oec (its Sentry id is for a hosted error tracker this server doesn't have).
                (fn [db url]
                  (let [{:keys [description allow-support-access?]} (flow/sub db ::form-values)]
                    (api/request db {:action "account.notify-bug-report"
                                     :params {:url url :description description
                                              :allow-support-access? (boolean allow-support-access?)
                                              :workspace-id (flow/sub db :workspace.state.get/active-workspace-id)
                                              :context (assoc (workspace-context) :captured-url (:url @captured))}}
                                 #(flow/dispatch ::finished %)
                                 #(flow/dispatch ::upload-failed %)))))

(defn- gzip
  "A promise of `text` gzipped (a Blob). Original: pako's gzip (Vec)."
  [text]
  (-> (js/Response. (.pipeThrough (.stream (js/Blob. #js [text])) (js/CompressionStream. "gzip")))
      (.blob)))

(defn- put!
  "PUTs `body` to `upload-url`, reporting progress from 0.2 to 0.8.
  Original: Tec (with Uec)."
  [upload-url url body]
  (let [xhr (js/XMLHttpRequest.)]
    (reset! upload xhr)
    (.open xhr "PUT" upload-url)
    (.setRequestHeader xhr "Content-Type" "application/edn")
    (set! (.. xhr -upload -onprogress)
          (fn [^js e]
            (when (and (.-lengthComputable e) (pos? (.-total e)))
              (flow/dispatch ::update-upload-progress (+ 0.2 (* 0.6 (min 1 (/ (.-loaded e) (.-total e)))))))))
    (set! (.-onload xhr)
          (fn []
            (reset! upload nil)
            (if (<= 200 (.-status xhr) 299)
              (flow/dispatch ::notify url)
              (flow/dispatch ::upload-failed {:status (.-status xhr) :error-text (.-responseText xhr)}))))
    (set! (.-onerror xhr) (fn [] (reset! upload nil) (flow/dispatch ::upload-failed {:status 0})))
    (.send xhr body)))

(flow/reg-event ::upload-state
                ;; Original: Wec.
                (fn [db {:keys [upload-url url]}]
                  (-> (gzip (pr-str (report-state @captured db)))
                      (.then #(put! upload-url url %))
                      (.catch #(flow/dispatch ::upload-failed {:status 0 :error-text (str %)})))
                  (set-progress db 0.2)))

(flow/reg-event ::submit
                ;; Original: Xec.
                (fn [db]
                  (-> (set-error db nil)
                      (api/request {:action "account.presign-bug-report" :params {}}
                                   #(flow/dispatch ::upload-state (:body %))
                                   #(flow/dispatch ::upload-failed %))
                      (set-progress 0))))

(defn show-report-bug-modal
  "Original: bfc."
  [db]
  (-> (capture! db)
      (root/set-modal-view ::report-bug)
      (userevent/track :help-menu {:type :open-report-bug})
      (assoc-in form-path {:description nil :allow-support-access? true})))

(flow/reg-event ::show-report-bug-modal show-report-bug-modal)
