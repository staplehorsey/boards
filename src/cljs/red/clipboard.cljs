(ns red.clipboard
  "Whether the browser lets the app read and write the clipboard.
  Original: pLd, lLd, j1a, h1a, oLd (main.js:182085, 226993-227014, 453938)."
  (:require [reagent.core :as r]))

(defn- engine []
  (let [ua (.-userAgent js/navigator)]
    (cond (re-find #"Firefox/" ua) :gecko
          (re-find #"Chrome/|Chromium/|Edg/" ua) :blink
          (re-find #"AppleWebKit/" ua) :webkit)))

(defn- clipboard-fn [k] (some-> js/navigator .-clipboard (aget k)))

(defonce ^{:doc "Original: pLd."} write-permission
  (r/atom (cond (#{:gecko :blink :webkit} (engine)) :granted
                (clipboard-fn "write") :prompt
                :else :unsupported)))

(defonce ^{:doc "Original: lLd."} read-permission
  (r/atom (cond (= :webkit (engine)) :granted
                (clipboard-fn "read") :prompt
                :else :unsupported)))

(defn- set-read-permission!
  "Original: h1a."
  [state]
  (when (not= @read-permission state) (reset! read-permission state)))

(defonce ^:private _query-read-permission
  ;; Original: j1a (Blink only).
  (when (= :blink (engine))
    (some-> js/navigator .-permissions
            (.query #js {:name "clipboard-read" :allowWithGesture false})
            (.then #(keyword (.-state %)) (constantly :unsupported))
            (.then set-read-permission!))))

(defn can-write? "Original: qLd." [] (= :granted @write-permission))
(defn can-read? "Original: rLd." [] (= :granted @read-permission))

(defn prompt-read!
  "Asks for clipboard access by reading it. Original: oLd."
  []
  (some-> (clipboard-fn "read") (.call (.-clipboard js/navigator))
          (.then #(set-read-permission! :granted) #(set-read-permission! :denied))))

(defn read-content
  "A promise of the clipboard's first item as {:html :text :files}, the files being
  its pictures, or nil when the app may not read the clipboard. Original: yLd
  with :silent? (xLd)."
  []
  (when (can-read?)
    (some-> (clipboard-fn "read") (.call (.-clipboard js/navigator))
            (.then (fn [items]
                     (when-let [^js item (first items)]
                       (let [types (array-seq (.-types item))
                             text-of #(if (some #{%} types)
                                        (-> (.getType item %) (.then (fn [b] (.text b))))
                                        (js/Promise.resolve nil))
                             image-type (first (filter #(.startsWith ^js % "image/") types))
                             image (if image-type
                                     (-> (.getType item image-type)
                                         (.then (fn [^js blob]
                                                  [(js/File. #js [blob] (str "image." (second (.split image-type "/")))
                                                             #js {:type (.-type blob)})])))
                                     (js/Promise.resolve nil))]
                         (-> (js/Promise.all #js [(text-of "text/html") (text-of "text/plain") image])
                             (.then (fn [[html text files]] (cond-> {:html html :text text} files (assoc :files files)))))))))
            (.catch (constantly nil)))))
