(ns app.transit
  "Transit encoding for persisted documents, with the original's custom tags:

    DateTime  goog.date.UtcDateTime, written as ISO-8601 UTC with milliseconds
    Date      goog.date.Date, written as YYYY-MM-DD
    paper     vector path (geom.paper/Path), written as its paper.js JSON
    AVLMap    sorted map, written as a plain map"
  (:require [cognitect.transit :as t]
            [geom.paper :as paper]
            [goog.date :as gdate]
            [goog.string :as gstring])
  (:import [goog.date UtcDateTime]))

(defn- pad [n width] (gstring/padNumber n width))

(defn format-date-time
  "2026-09-29T21:08:16.478Z. Matches the original writer exactly."
  [^js d]
  (str (.getUTCFullYear d) "-" (pad (inc (.getUTCMonth d)) 2) "-" (pad (.getUTCDate d) 2)
       "T" (pad (.getUTCHours d) 2) ":" (pad (.getUTCMinutes d) 2) ":" (pad (.getUTCSeconds d) 2)
       "." (pad (.getUTCMilliseconds d) 3) "Z"))

(defn parse-date-time [s]
  (UtcDateTime.fromIsoString s))

(defn now [] (UtcDateTime.))

;; Printed as the original prints a date: #inst "2026-10-09T00:31:42.675-00:00".
(extend-protocol IPrintWithWriter
  UtcDateTime
  (-pr-writer [d writer _]
    (-write writer (str "#inst \"" (.replace ^string (format-date-time d) "Z" "-00:00") "\""))))

(def ^:private write-handlers
  {UtcDateTime (t/write-handler (constantly "DateTime") format-date-time)
   gdate/Date (t/write-handler (constantly "Date") #(.toIsoString ^js % true false))
   paper/Path (t/write-handler (constantly "paper") paper/->json)
   PersistentTreeMap (t/write-handler (constantly "AVLMap") #(into {} %))})

(def ^:private read-handlers
  {"DateTime" parse-date-time
   "Date" (fn [s]
            (let [[_ y m d] (re-find #"(\d{4})-(\d{2})-(\d{2})" s)]
              (gdate/Date. (js/parseInt y 10) (dec (js/parseInt m 10)) (js/parseInt d 10))))
   "paper" paper/from-json
   "AVLMap" #(into (sorted-map) %)
   "u" uuid})

(def ^:private writer (t/writer :json {:handlers write-handlers}))
(def ^:private reader (t/reader :json {:handlers read-handlers}))

(defn write [value] (t/write writer value))
(defn read [text] (t/read reader text))
