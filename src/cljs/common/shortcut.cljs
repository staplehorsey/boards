(ns common.shortcut
  "Keyboard shortcut labels, e.g. \"defmod-e\" (the platform modifier + E)."
  (:require [clojure.string :as str]
            [uni.core :refer [css cx]]))

(def mac? (boolean (re-find #"Mac|iPhone|iPad" (.-platform js/navigator))))

(declare parse)

(defn- key-label [k]
  (case k
    "defmod" (if mac? "⌘" "Ctrl")
    "shift" (if mac? "⇧" "Shift")
    "alt" (if mac? "⌥" "Alt")
    "ctrl" (if mac? "⌃" "Ctrl")
    (str/upper-case k)))

(defn key-labels
  "The labels of a shortcut's keys, in order. Original: $W.CNc."
  [s]
  (map key-label (apply concat (parse s))))

(defn parse
  "Shortcut string -> sequence of key groups; `a b` is a sequence, `x||y` alternatives."
  [s]
  (->> (str/split s #"(?:\s|\|\||\.\.\.)")
       (remove str/blank?)
       (map #(str/split % #"-(?!$)"))))

;; TODO(parity): the original (main.js:450431) renders each key in styled
;; chips with :then/:or separators and elevated colors; ported minimally.
(defn shortcut [keys & {:keys [margin? class style]}]
  (into [:span {:class (cx (css :display :inline-flex :vertical-align :middle :font-size "12px" :line-height 1 :font-weight 500)
                           (when margin? (css :margin-left "10px")) class)
                :style style}]
        (for [group (if (string? keys) (parse keys) keys)]
          (into [:<>] (map (fn [k] [:span (key-label k)]) group)))))
