(ns red.platform
  "Facts about the host, fixed at startup. (Loadable under node too, which the
  unit tests run in.)")

(def desktop-app?
  "Running inside the desktop (Electron) shell."
  (and (exists? js/window) (some? (.-electronApi js/window))))

(defn- matches-device? [kind]
  (let [ua (.-userAgent js/navigator)]
    (case kind
      "mobile" (boolean (re-find #"(?i)Mobi|iPhone|Android.+Mobile" ua))
      "tablet" (boolean (re-find #"(?i)iPad|Tablet|Android(?!.*Mobile)" ua)))))

(def mobile? (matches-device? "mobile"))
(def tablet? (matches-device? "tablet"))

(def touch?
  "A touch-capable device (touch events follow with emulated mouse events)."
  (or (and (exists? js/window) (exists? js/window.ontouchstart)) (pos? (.-maxTouchPoints js/navigator))))

;; Apple platforms use Command for defmod shortcuts. Original: $W.nr.
(def mac? (boolean (re-find #"Mac|iPhone|iPad" (.-platform js/navigator))))

(def ios?
  "iOS or iPadOS: an iPad/iPhone, or touch on the WebKit engine (iPadOS
  reports itself as a Mac). Original: UK."
  (let [ua (.-userAgent js/navigator)]
    (boolean (or (re-find #"iPad|iPhone|iPod" ua)
                 (and touch? (re-find #"AppleWebKit" ua) (not (re-find #"Chrome|Chromium|Edg|Firefox" ua)))))))
