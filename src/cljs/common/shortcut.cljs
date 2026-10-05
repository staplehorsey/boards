(ns common.shortcut
  "Keyboard shortcut labels, e.g. \"defmod-e\" (the platform modifier + E)."
  (:require [clojure.string :as str]
            [common.elevated :as elevated]
            [common.icon :refer [icon]]
            [uni.core :refer [css cx]]))

(def mac? (boolean (re-find #"Mac|iPhone|iPad" (.-platform js/navigator))))

(defn- key-label
  "The label of one key name. Original: ANc."
  [k]
  (case (str/lower-case k)
    "shift" (if mac? "⇧" "Shift")
    "ctrl" (if mac? "⌃" "Ctrl")
    "alt" (if mac? "⌥" "Alt")
    "meta" (if mac? "⌘" "Win")
    "defmod" (if mac? "⌘" "Ctrl")
    "delete" (if mac? "⌫" "Delete")
    "enter" "↵"
    "esc" "Esc"
    "backspace" "⌫"
    "space" "Space"
    "tab" "Tab"
    (str/upper-case k)))

(defn- split-keeping
  "Splits `s` at `re`, keeping the separators. Original: fEa."
  [s re]
  (loop [s s acc []]
    (if-let [m (re-find re s)]
      (let [sep (if (string? m) m (first m)) i (.indexOf s sep)]
        (recur (subs s (+ i (count sep))) (conj acc (subs s 0 i) sep)))
      (conj acc s))))

(defn key-labels
  "A shortcut string -> its labels in order; a space between keys becomes :then,
  `||` :or and `...` :... . Original: $W.CNc."
  [s]
  (into [] (mapcat (fn [part]
                     (case part
                       " " [:then]
                       "||" [:or]
                       "..." [:...]
                       (map key-label (str/split part #"-(?!$)")))))
        (remove empty? (split-keeping s #"(?:\s|\|\||\.\.\.)"))))

;; Keys drawn as icons. Original: spi.
(def ^:private key-icons
  {"↵" :shortcut-enter-12 "⌫" :shortcut-backspace-12 "⌘" :shortcut-cmd-12 "⌥" :shortcut-alt-12
   "⬆︎" :shortcut-shift-12 "⇧" :shortcut-shift-12 "⌃" :shortcut-ctrl-12})

(def ^:private separators #{:or :... :then})

(defn- shortcut* [keys {:keys [margin? class style inner-class inner-style light?]}]
  (let [labels (if (string? keys) (key-labels keys) keys)
        elevated? (elevated/elevated?)]
    (into [:span {:class (cx (when margin? (css :margin-left "10px"))
                             (css :display :inline-flex :vertical-align :middle :font-size "12px" :line-height 1
                                  :font-weight 500 "us-ed62e57f us-160008ad")
                             class)
                  :style style}]
          (for [[i k] (map-indexed vector labels)
                :let [separator? (contains? separators k)
                      key-icon (get key-icons k)]]
            ^{:key i}
            [:span {:class (cx (css :border-radius "1.5px" :display :inline-flex :align-items :center
                                    :justify-content :center :vertical-align :baseline :text-align :center
                                    :min-width "18px" :height "18px")
                               (when (pos? i) (css :margin-left "4px"))
                               (cond
                                 separator? [(if elevated? (css :color (v :fg-subtler-elevated)) (css :color (v :fg-subtler)))
                                             (css :letter-spacing ".8px")
                                             (css :padding-block "2px")
                                             (css :background-color "#0000")]
                                 light? [(css :color "var(--shortcut-color,var(--fg-base))")
                                         (css :background-color "var(--shortcut-bg-color,var(--bg-shortcut))")]
                                 :else [(css :color "var(--shortcut-color,var(--fg-base-elevated))")
                                        (css :background-color "var(--shortcut-bg-color,var(--bg-shortcut-elevated))")])
                               (when-not separator?
                                 (if key-icon (css :padding-inline "3px") (css :padding-inline "4px")))
                               inner-class)
                    :style inner-style}
             (if key-icon
               [icon {:icon key-icon}]
               [:span {:class (css :display :contents)}
                (case k :then "then" :or "or" :... "…" k)])]))))

(defn shortcut
  "A shortcut's keys as chips: a string such as \"defmod-shift-z\" or a vector
  of labels. Original: $W.QP."
  [keys & {:as opts}]
  [:f> shortcut* keys opts])
