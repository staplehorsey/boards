(ns app.views.snacks
  "Relative times (\"4 days ago\") and timestamps. Original: $W.rsd, $W.hsd,
  the :app.views.snacks/humanize sub (bX) and the <time> element $W.g6
  (main.js:222075-222100, 450750-450775, 451146-451185)."
  (:require [uni.flow :as flow]))

(defn- format-number [n] (.format (js/Intl.NumberFormat.) n))

(defn- plural
  "Original: $W.pl."
  [n one many]
  (str (format-number n) " " (if (= 1 n) one many)))

(def formatters
  "Original: $W.hsd."
  {:days #(plural % "day" "days")
   :hours #(plural % "hour" "hours")
   :weeks #(plural % "week" "weeks")
   :seconds (constantly "moments")
   :report-past #(str % " ago")
   :millennia #(plural % "millenium" "millennia")
   :months #(plural % "month" "months")
   :decades #(plural % "decade" "decades")
   :years #(plural % "year" "years")
   :centuries #(plural % "century" "centuries")
   :report-future #(str "in " %)
   :minutes #(plural % "minute" "minutes")})

(defn humanize
  "How long ago (or until) `t`, in its largest whole unit. Original: $W.rsd."
  ([t] (humanize t nil))
  ([t {:keys [now formatters*]}]
   (let [now (or now (js/Date.now))
         fs (merge formatters formatters*)
         secs (js/Math.abs (js/Math.floor (/ (- t now) 1000)))
         fmt (fn [n unit] ((get fs unit) n))
         [n unit] (some (fn [[n unit]] (when (pos? n) [n unit]))
                        [[(js/Math.floor (/ secs 314496e5)) :millennia]
                         [(js/Math.floor (/ secs 314496e4)) :centuries]
                         [(js/Math.floor (/ secs 314496e3)) :decades]
                         [(js/Math.floor (/ secs 31449600)) :years]
                         [(js/Math.floor (/ secs 2419200)) :months]
                         [(js/Math.floor (/ secs 604800)) :weeks]
                         [(js/Math.floor (/ secs 86400)) :days]
                         [(js/Math.round (/ secs 3600)) :hours]
                         [(js/Math.round (/ secs 60)) :minutes]
                         [secs :seconds]])]
     ((get fs (if (< now t) :report-future :report-past)) (fmt (or n 0) (or unit :seconds))))))

;; The original's input is :red.time/now-utc at a precision that depends on
;; the age (so the text refreshes); here it is computed when rendered.
(flow/reg-sub ::humanize (fn [_ t & {:keys [formatters]}] (when t (humanize t {:formatters* formatters}))))

(defn- title
  "Original: Msd."
  [t options]
  (when t
    (.toLocaleString (js/Date. t) js/undefined (clj->js (or options {:timeZoneName "short"})))))

(defn time-el
  "A <time> showing `children`, titled with the full date. Original: $W.g6."
  [{:keys [class style title-options unix-timestamp]} & children]
  (into [:time {:class class :style style :title (title unix-timestamp title-options)
                :timestamp (some-> unix-timestamp js/Date. .toISOString)}]
        children))
