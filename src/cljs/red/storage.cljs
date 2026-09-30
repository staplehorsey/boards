(ns red.storage
  "localStorage access that logs instead of throwing (private mode, quota)."
  (:require [cljs.reader :as reader]))

(defn get-item [key]
  (try (.getItem js/localStorage key)
       (catch :default e (js/console.error "Error getting from localStorage:" e) nil)))

(defn set-item [key value]
  (try (.setItem js/localStorage key value)
       (catch :default e (js/console.error (str "Error storing in localStorage:" e)) nil)))

(defn remove-item [key]
  (try (.removeItem js/localStorage key)
       (catch :default e (js/console.error "Error removing from localStorage:" e) nil)))

(defn get-edn
  "The EDN value stored under `key`, or nil if missing or unreadable."
  [key]
  (try (some-> (get-item key) reader/read-string)
       (catch :default _ nil)))

(defn set-edn [key value] (set-item key (pr-str value)))
