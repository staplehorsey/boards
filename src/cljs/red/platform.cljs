(ns red.platform
  "Facts about the host, fixed at startup.")

(def desktop-app?
  "Running inside the desktop (Electron) shell."
  (some? (.-electronApi js/window)))

(defn- matches-device? [kind]
  (let [ua (.-userAgent js/navigator)]
    (case kind
      "mobile" (boolean (re-find #"(?i)Mobi|iPhone|Android.+Mobile" ua))
      "tablet" (boolean (re-find #"(?i)iPad|Tablet|Android(?!.*Mobile)" ua)))))

(def mobile? (matches-device? "mobile"))
(def tablet? (matches-device? "tablet"))
