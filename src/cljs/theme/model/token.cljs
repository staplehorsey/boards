(ns theme.model.token
  "Semantic color tokens (:canvas, :sticky-fill, :card-border, …) resolved
  to CSS colors for light and dark mode. A token takes the object's color key
  and the theme; tokens appear in styles as \"token/color\" strings (e.g.
  \"sticky-fill/yellow\", optionally \"/alpha\"), which the canvas color map
  and CSS variables resolve."
  (:require [clojure.string :as str]
            [red.color :as color]
            [theme.model :as m]
            [thi.ng.color.core :as col]))

(defmulti token->light-csscol (fn [token _color _theme] token))
(defmulti token->dark-csscol (fn [token _color _theme] token))

(defmethod token->light-csscol :default [token color theme]
  (js/console.warn (str "token->light-csscol not implemented for token " token ", returning default color"))
  (m/csscol theme color))

(defmethod token->dark-csscol :default [token color theme]
  (js/console.warn (str "token->dark-csscol not implemented for token " token ", returning default color"))
  (m/dark-bg-csscol theme color))

(defmethod token->light-csscol :canvas [_ color theme]
  "#F0F4F7")
(defmethod token->dark-csscol :canvas [_ color theme]
  "oklch(20% 0.0201 248)")
(defmethod token->light-csscol :grid-minor [_ color theme]
  (if (= :tasks color)
    "oklch(85% 0.019119 248)"
    (if (= :notes color)
      "oklch(85% 0.019119 248)"
      "#BCC7D1")))
(defmethod token->dark-csscol :grid-minor [_ color theme]
  "oklch(40% 0.0333 248)")
(defmethod token->light-csscol :grid-major [_ color theme]
  "#C8D3DE")
(defmethod token->dark-csscol :grid-major [_ color theme]
  "oklch(33% 0.029558 248)")
(defmethod token->light-csscol :bg [_ color theme]
  (m/csscol theme color))
(defmethod token->dark-csscol :bg [_ color theme]
  (m/dark-bg-csscol theme color))
(defmethod token->light-csscol :text-col [_ color theme]
  (if (= :default color)
    (m/csscol theme :text)
    (m/csscol theme color)))
(defmethod token->dark-csscol :text-col [_ color theme]
  (m/dark-fg-csscol theme color))
(defmethod token->light-csscol :text [_ color theme]
  (m/csscol theme :text))
(defmethod token->dark-csscol :text [_ color theme]
  (m/dark-bg-csscol theme :text))
(defmethod token->light-csscol :text-auto [_ color theme]
  (m/text-csscol theme color))
(defmethod token->dark-csscol :text-auto [_ color theme]
  (m/dark-mode-text-csscol theme color))
(defmethod token->light-csscol :text-link [_ color theme]
  (m/csscol theme :blue))
(defmethod token->dark-csscol :text-link [_ color theme]
  (m/dark-fg-csscol theme :blue))
(defmethod token->light-csscol :ref-bg [_ color theme]
  (color/tint (m/csscol theme :blue) 0.2))
(defmethod token->dark-csscol :ref-bg [_ color theme]
  (color/shade (m/dark-bg-csscol theme :blue) 0.5))
(defmethod token->light-csscol :ref-bg-neutral [_ color theme]
  "#FFFFFF")
(defmethod token->dark-csscol :ref-bg-neutral [_ color theme]
  "oklch(20% 0.0201 248)")
(defmethod token->light-csscol :person-chip-border [_ color theme]
  (color/with-alpha "#003766" 0.18))
(defmethod token->dark-csscol :person-chip-border [_ color theme]
  (color/with-alpha "#798086" 0.5))
(defmethod token->light-csscol :person-chip-bg [_ color theme]
  (color/with-alpha "#FFFFFF" 0.9))
(defmethod token->dark-csscol :person-chip-bg [_ color theme]
  "oklch(20% 0.0201 248 / 50%)")
(defmethod token->light-csscol :person-chip-bg-inverted [_ color theme]
  "oklch(20% 0.0201 248 / 50%)")
(defmethod token->dark-csscol :person-chip-bg-inverted [_ color theme]
  "oklch(20% 0.0201 248 / 50%)")
(defmethod token->light-csscol :person-chip-bg-inverted-hover [_ color theme]
  (color/with-alpha "#003766" 0.18))
(defmethod token->dark-csscol :person-chip-bg-inverted-hover [_ color theme]
  (color/with-alpha "#003766" 0.18))
(defmethod token->light-csscol :person-chip-border-neutral [_ color theme]
  "#FFFFFF")
(defmethod token->dark-csscol :person-chip-border-neutral [_ color theme]
  "oklch(96% 0.00537 248)")
(defmethod token->light-csscol :person-chip-border-inverted [_ color theme]
  "oklch(96% 0.00537 248)")
(defmethod token->dark-csscol :person-chip-border-inverted [_ color theme]
  "oklch(96% 0.00537 248)")
(defmethod token->light-csscol :person-chip-text [_ color theme]
  (token->light-csscol :text color theme))
(defmethod token->dark-csscol :person-chip-text [_ color theme]
  "oklch(85% 0.019119 248)")
(defmethod token->light-csscol :person-chip-text-inverted [_ color theme]
  (token->light-csscol :text-auto color theme))
(defmethod token->dark-csscol :person-chip-text-inverted [_ color theme]
  "oklch(85% 0.019119 248)")
(defmethod token->light-csscol :checklist-done [_ color theme]
  "oklch(20% 0.0201 248)")
(defmethod token->dark-csscol :checklist-done [_ color theme]
  "#FFFFFF")
(defmethod token->light-csscol :checklist-hover [_ color theme]
  "oklch(90% 0.014 248)")
(defmethod token->dark-csscol :checklist-hover [_ color theme]
  "oklch(45% 0.032666 248)")
(defmethod token->light-csscol :code-bg [_ color theme]
  (if (= :code-light-mode-inverse color)
    "oklch(0% 0 248 / 30%)"
    "oklch(90% 0.014 248 / 50%)"))
(defmethod token->dark-csscol :code-bg [_ color theme]
  (if (= :code-dark-mode-inverse color)
    "oklch(90% 0.014 248 / 50%)"
    "oklch(0% 0 248 / 40%)"))
(defmethod token->light-csscol :code-border [_ color theme]
  (if (= :code-light-mode-inverse color)
    "oklch(100% 0 248 / 20%)"
    "oklch(0% 0 248 / 10%)"))
(defmethod token->dark-csscol :code-border [_ color theme]
  (if (= :code-dark-mode-inverse color)
    "oklch(0% 0 248 / 10%)"
    "oklch(100% 0 248 / 20%)"))
(defmethod token->light-csscol :code-line-number [_ color theme]
  (if (= :code-light-mode-inverse color)
    "oklch(100% 0 248 / 50%)"
    "oklch(0% 0 248 / 30%)"))
(defmethod token->dark-csscol :code-line-number [_ color theme]
  (if (= :code-dark-mode-inverse color)
    "oklch(0% 0 248 / 30%)"
    "oklch(100% 0 248 / 50%)"))
(defmethod token->light-csscol :code-bg-inverse [_ color theme]
  "oklch(0% 0 248 / 30%)")
(defmethod token->dark-csscol :code-bg-inverse [_ color theme]
  "oklch(90% 0.014 248 / 50%)")
(defmethod token->light-csscol :code-border-inverse [_ color theme]
  "oklch(100% 0 248 / 20%)")
(defmethod token->dark-csscol :code-border-inverse [_ color theme]
  "oklch(0% 0 248 / 10%)")
(defmethod token->light-csscol :code-line-number-inverse [_ color theme]
  "oklch(100% 0 248 / 50%)")
(defmethod token->dark-csscol :code-line-number-inverse [_ color theme]
  "oklch(0% 0 248 / 30%)")
(defmethod token->light-csscol :syntax-comment [_ color theme]
  "oklch(60% 0.0289 248)")
(defmethod token->dark-csscol :syntax-comment [_ color theme]
  "oklch(70% 0.026 248)")
(defmethod token->light-csscol :syntax-comment-light [_ color theme]
  "oklch(60% 0.0289 248)")
(defmethod token->dark-csscol :syntax-comment-light [_ color theme]
  "oklch(60% 0.0289 248)")
(defmethod token->light-csscol :syntax-comment-dark [_ color theme]
  "oklch(70% 0.026 248)")
(defmethod token->dark-csscol :syntax-comment-dark [_ color theme]
  "oklch(70% 0.026 248)")
(defmethod token->light-csscol :syntax-punctuation [_ color theme]
  "oklch(45% 0.032666 248)")
(defmethod token->dark-csscol :syntax-punctuation [_ color theme]
  "oklch(65% 0.027493 248)")
(defmethod token->light-csscol :syntax-punctuation-light [_ color theme]
  "oklch(45% 0.032666 248)")
(defmethod token->dark-csscol :syntax-punctuation-light [_ color theme]
  "oklch(45% 0.032666 248)")
(defmethod token->light-csscol :syntax-punctuation-dark [_ color theme]
  "oklch(65% 0.027493 248)")
(defmethod token->dark-csscol :syntax-punctuation-dark [_ color theme]
  "oklch(65% 0.027493 248)")
(defmethod token->light-csscol :syntax-symbol [_ color theme]
  "oklch(50% 0.2557 301)")
(defmethod token->dark-csscol :syntax-symbol [_ color theme]
  "oklch(70% 0.1666 301)")
(defmethod token->light-csscol :syntax-symbol-light [_ color theme]
  "oklch(50% 0.2557 301)")
(defmethod token->dark-csscol :syntax-symbol-light [_ color theme]
  "oklch(50% 0.2557 301)")
(defmethod token->light-csscol :syntax-symbol-dark [_ color theme]
  "oklch(70% 0.1666 301)")
(defmethod token->dark-csscol :syntax-symbol-dark [_ color theme]
  "oklch(70% 0.1666 301)")
(defmethod token->light-csscol :syntax-string [_ color theme]
  "oklch(60% 0.1061 184)")
(defmethod token->dark-csscol :syntax-string [_ color theme]
  "oklch(70% 0.1129 184)")
(defmethod token->light-csscol :syntax-string-light [_ color theme]
  "oklch(60% 0.1061 184)")
(defmethod token->dark-csscol :syntax-string-light [_ color theme]
  "oklch(60% 0.1061 184)")
(defmethod token->light-csscol :syntax-string-dark [_ color theme]
  "oklch(70% 0.1129 184)")
(defmethod token->dark-csscol :syntax-string-dark [_ color theme]
  "oklch(70% 0.1129 184)")
(defmethod token->light-csscol :syntax-operator [_ color theme]
  "oklch(50% 0.0782 20)")
(defmethod token->dark-csscol :syntax-operator [_ color theme]
  "oklch(60% 0.0783 20)")
(defmethod token->light-csscol :syntax-operator-light [_ color theme]
  "oklch(50% 0.0782 20)")
(defmethod token->dark-csscol :syntax-operator-light [_ color theme]
  "oklch(50% 0.0782 20)")
(defmethod token->light-csscol :syntax-operator-dark [_ color theme]
  "oklch(60% 0.0783 20)")
(defmethod token->dark-csscol :syntax-operator-dark [_ color theme]
  "oklch(60% 0.0783 20)")
(defmethod token->light-csscol :syntax-keyword [_ color theme]
  "oklch(60% 0.1489 249)")
(defmethod token->dark-csscol :syntax-keyword [_ color theme]
  "oklch(70% 0.1154 249)")
(defmethod token->light-csscol :syntax-keyword-light [_ color theme]
  "oklch(60% 0.1489 249)")
(defmethod token->dark-csscol :syntax-keyword-light [_ color theme]
  "oklch(60% 0.1489 249)")
(defmethod token->light-csscol :syntax-keyword-dark [_ color theme]
  "oklch(70% 0.1154 249)")
(defmethod token->dark-csscol :syntax-keyword-dark [_ color theme]
  "oklch(70% 0.1154 249)")
(defmethod token->light-csscol :syntax-function [_ color theme]
  "oklch(60% 0.1775 16)")
(defmethod token->dark-csscol :syntax-function [_ color theme]
  "oklch(70% 0.1776 16)")
(defmethod token->light-csscol :syntax-function-light [_ color theme]
  "oklch(60% 0.1775 16)")
(defmethod token->dark-csscol :syntax-function-light [_ color theme]
  "oklch(60% 0.1775 16)")
(defmethod token->light-csscol :syntax-function-dark [_ color theme]
  "oklch(70% 0.1776 16)")
(defmethod token->dark-csscol :syntax-function-dark [_ color theme]
  "oklch(70% 0.1776 16)")
(defmethod token->light-csscol :syntax-variable [_ color theme]
  "oklch(70% 0.1353 89)")
(defmethod token->dark-csscol :syntax-variable [_ color theme]
  "oklch(90% 0.0959 89)")
(defmethod token->light-csscol :syntax-variable-light [_ color theme]
  "oklch(70% 0.1353 89)")
(defmethod token->dark-csscol :syntax-variable-light [_ color theme]
  "oklch(70% 0.1353 89)")
(defmethod token->light-csscol :syntax-variable-dark [_ color theme]
  "oklch(90% 0.0959 89)")
(defmethod token->dark-csscol :syntax-variable-dark [_ color theme]
  "oklch(90% 0.0959 89)")
(defmethod token->light-csscol :code-bg-subtle [_ color theme]
  (color/with-alpha "#000000" 0.1))
(defmethod token->dark-csscol :code-bg-subtle [_ color theme]
  "oklch(62% 0.028346 248 / 30%)")
(defmethod token->light-csscol :code-divider [_ color theme]
  "oklch(74% 0.024853 248)")
(defmethod token->dark-csscol :code-divider [_ color theme]
  "oklch(62% 0.028346 248)")
(defmethod token->light-csscol :code-bg-mono [_ color theme]
  (color/with-alpha "#000000" 0.1))
(defmethod token->dark-csscol :code-bg-mono [_ color theme]
  (color/with-alpha "#000000" 0.1))
(defmethod token->light-csscol :highlight-bg [_ color theme]
  "oklch(84% 0.141306 89 / 35%)")
(defmethod token->dark-csscol :highlight-bg [_ color theme]
  "oklch(84% 0.141306 89 / 20%)")
(defmethod token->light-csscol :selection-focus [_ color theme]
  "oklch(60% 0.1489 249 / 14%)")
(defmethod token->dark-csscol :selection-focus [_ color theme]
  "oklch(70% 0.1154 249 / 24%)")
(defmethod token->light-csscol :selection-blur [_ color theme]
  "color-mix(in oklab, #003766 8%, transparent)")
(defmethod token->dark-csscol :selection-blur [_ color theme]
  "color-mix(in oklab, #798086 50%, transparent)")
(defmethod token->light-csscol :selection-focus-mono [_ color theme]
  "oklch(70% 0.1154 249 / 24%)")
(defmethod token->dark-csscol :selection-focus-mono [_ color theme]
  "oklch(70% 0.1154 249 / 24%)")
(defmethod token->light-csscol :placeholder [_ color theme]
  "oklch(65% 0.027493 248)")
(defmethod token->dark-csscol :placeholder [_ color theme]
  "oklch(80% 0.0227 248)")
(defmethod token->light-csscol :search-menu-text [_ color theme]
  "oklch(75% 0.024562 248)")
(defmethod token->dark-csscol :search-menu-text [_ color theme]
  "oklch(65% 0.027493 248)")
(defmethod token->light-csscol :shadow [_ color theme]
  "#000000")
(defmethod token->dark-csscol :shadow [_ color theme]
  "#FFFFFF")
(defmethod token->light-csscol :shadow-fill [_ color theme]
  (str "rgba(0,0,0," (color/shadow-alpha (token->light-csscol :bg color theme)) ")"))
(defmethod token->dark-csscol :shadow-fill [_ color theme]
  "rgba(0,0,0,0)")
(defmethod token->light-csscol :fill-outline [_ color theme]
  (m/fill-outline-csscol theme color))
(defmethod token->dark-csscol :fill-outline [_ color theme]
  (color/shade (m/dark-bg-csscol theme color) 0.3))
(defmethod token->light-csscol :stroke-outline [_ color theme]
  (m/stroke-csscol theme color false))
(defmethod token->dark-csscol :stroke-outline [_ color theme]
  (or (m/dark-outline-stroke theme color) (m/dark-bg-csscol theme color)))
(defmethod token->light-csscol :stroke-outline-no-fill [_ color theme]
  (m/stroke-csscol theme color true))
(defmethod token->dark-csscol :stroke-outline-no-fill [_ color theme]
  (m/dark-bg-csscol theme color))
(defmethod token->light-csscol :outline-swatch [_ color theme]
  (if (m/custom-color? theme color)
    (m/csscol theme color)
    (color/tint (m/csscol theme color) 0.7)))
(defmethod token->dark-csscol :outline-swatch [_ color theme]
  (m/dark-bg-csscol theme color))
(defmethod token->light-csscol :sd-stem [_ color theme]
  "oklch(85% 0.019119 248)")
(defmethod token->dark-csscol :sd-stem [_ color theme]
  "oklch(62% 0.028346 248)")
(defmethod token->light-csscol :table-cell-bg [_ color theme]
  (m/csscol theme color))
(defmethod token->dark-csscol :table-cell-bg [_ color theme]
  (m/dark-bg-csscol theme color))
(defmethod token->light-csscol :table-cell-outline-bg [_ color theme]
  (color/tint (m/fill-base-csscol theme color) 0.2))
(defmethod token->dark-csscol :table-cell-outline-bg [_ color theme]
  (color/shade (m/dark-bg-csscol theme color) 0.3))
(defmethod token->light-csscol :table-cell-outline-bg-alt [_ color theme]
  ;; The 20% fill composited over the light gray row background.
  (let [fg (color/->rgba (color/with-alpha (m/fill-base-csscol theme color) 0.2))
        bg (color/->rgba "oklch(96% 0.00537 248)")
        a (col/alpha fg)
        mix (fn [ch] (+ (* a (ch fg)) (* (- 1 a) (ch bg))))]
    (color/css-str (col/rgba (mix col/red) (mix col/green) (mix col/blue)))))
(defmethod token->dark-csscol :table-cell-outline-bg-alt [_ color theme]
  (color/tint (color/shade (m/dark-bg-csscol theme color) 0.3) 0.95))
(defmethod token->light-csscol :table-cell-outline-border [_ color theme]
  (if (= :white color)
    "oklch(92% 0.011467 248)"
    (color/shade (color/tint (m/csscol theme color) 0.3) 0.9)))
(defmethod token->dark-csscol :table-cell-outline-border [_ color theme]
  (if (= :white color)
    "oklch(40% 0.0333 248)"
    (color/shade (m/dark-fg-csscol theme color) 0.5)))
(defmethod token->light-csscol :table-cell-border [_ color theme]
  (if (= :white color)
    "oklch(92% 0.011467 248)"
    (color/tint (m/csscol theme color) 0.88)))
(defmethod token->dark-csscol :table-cell-border [_ color theme]
  (if (= :white color)
    "oklch(40% 0.0333 248)"
    (color/shade (m/dark-bg-csscol theme color) 0.8)))
(defmethod token->light-csscol :sticky-fill [_ color theme]
  (let [css (m/csscol theme color)]
    (if (m/custom-color? theme color) css (color/tint css 0.4))))
(defmethod token->dark-csscol :sticky-fill [_ color theme]
  (let [css (m/dark-bg-csscol theme color)]
    (if (m/custom-color? theme color) css (color/shade (color/tint css 0.7) 0.7))))
(defmethod token->light-csscol :sticky-outline [_ color theme]
  "rgba(0,0,0,0.03)")
(defmethod token->dark-csscol :sticky-outline [_ color theme]
  "rgba(255,255,255,0.1)")
(defmethod token->light-csscol :sticky-text [_ color theme]
  (m/csscol theme (if (color/dark-text? (token->light-csscol :sticky-fill color theme)) :text :white)))
(defmethod token->dark-csscol :sticky-text [_ color theme]
  (m/dark-bg-csscol theme (if (color/dark-text? (token->dark-csscol :sticky-fill color theme)) :white :text)))
(defmethod token->light-csscol :card-bg [_ color theme]
  (m/csscol theme color))
(defmethod token->dark-csscol :card-bg [_ color theme]
  (m/dark-bg-csscol theme color))
(defmethod token->light-csscol :card-border [_ color theme]
  (let [[bg accent] (m/color-pair color)]
    (if (= :white bg accent)
      (color/shade (token->light-csscol :card-bg bg theme) 0.92)
      "rgba(0,0,0,0)")))
(defmethod token->dark-csscol :card-border [_ color theme]
  (let [[bg accent] (m/color-pair color)]
    (if (= :white bg accent)
      (color/tint (token->dark-csscol :card-bg bg theme) 0.92)
      "rgba(0,0,0,0)")))
(defmethod token->light-csscol :card-text [_ color theme]
  (m/text-csscol theme color))
(defmethod token->dark-csscol :card-text [_ color theme]
  (m/dark-mode-text-csscol theme color))
(defmethod token->light-csscol :card-input-bg [_ color theme]
  (m/csscol theme :white))
(defmethod token->dark-csscol :card-input-bg [_ color theme]
  (m/dark-bg-csscol theme :white))
(defmethod token->light-csscol :card-input-text [_ color theme]
  (token->light-csscol :text color theme))
(defmethod token->dark-csscol :card-input-text [_ color theme]
  (token->dark-csscol :text color theme))
(defmethod token->light-csscol :card-badge [_ color theme]
  (color/with-alpha (token->light-csscol :card-text color theme) 0.8))
(defmethod token->dark-csscol :card-badge [_ color theme]
  (color/with-alpha (token->dark-csscol :card-text color theme) 0.8))
(defmethod token->light-csscol :card-tag-text [_ color theme]
  (color/with-alpha (if (= :white color)
                      (m/csscol theme :default)
                      (token->light-csscol :card-text color theme)) 0.8))
(defmethod token->dark-csscol :card-tag-text [_ color theme]
  (color/with-alpha (token->dark-csscol :card-text color theme) 0.8))
(defmethod token->light-csscol :card-tag-border [_ color theme]
  (if (= :white color)
    "oklch(96% 0.00537 248 / 80%)"
    (color/with-alpha (token->light-csscol :card-tag-text color theme) 0.2)))
(defmethod token->dark-csscol :card-tag-border [_ color theme]
  (color/with-alpha (token->dark-csscol :card-tag-text color theme) 0.2))
(defmethod token->light-csscol :card-tag-icon [_ color theme]
  (let [[bg accent] (m/color-pair color)]
    (case bg
      (:white :light-gray) (m/csscol theme accent)
      (:silver :default) (m/dark-fg-csscol theme accent)
      (token->light-csscol :card-tag-text bg theme))))
(defmethod token->dark-csscol :card-tag-icon [_ color theme]
  (let [[bg accent] (m/color-pair color)]
    (case bg
      (:white :light-gray) (m/dark-fg-csscol theme accent)
      (:silver :default) (m/dark-bg-csscol theme accent)
      (token->dark-csscol :card-tag-text bg theme))))
(defmethod token->light-csscol :stack-bg [_ color theme]
  (m/csscol theme :white))
(defmethod token->dark-csscol :stack-bg [_ color theme]
  (m/dark-bg-csscol theme :white))
(defmethod token->light-csscol :stack-text [_ color theme]
  (m/csscol theme :text))
(defmethod token->dark-csscol :stack-text [_ color theme]
  "#FFFFFF")
(defmethod token->light-csscol :stack-icon [_ color theme]
  "oklch(47% 0.032202 248)")
(defmethod token->dark-csscol :stack-icon [_ color theme]
  "oklch(96% 0.00537 248)")
(defmethod token->light-csscol :stack-card-placeholder [_ color theme]
  "oklch(96% 0.00537 248)")
(defmethod token->dark-csscol :stack-card-placeholder [_ color theme]
  "oklch(40% 0.0333 248)")
(defmethod token->light-csscol :task-accent [_ color theme]
  (if (contains? m/neutral-or-none-keys color)
    "oklch(47% 0.032202 248)"
    (m/csscol theme color)))
(defmethod token->dark-csscol :task-accent [_ color theme]
  (if (contains? m/neutral-or-none-keys color)
    "oklch(74% 0.024853 248)"
    (m/dark-fg-csscol theme color)))
(defmethod token->light-csscol :task-chip-border [_ color theme]
  (if (contains? #{nil :white} color)
    "oklch(96% 0.00537 248)"
    (color/with-alpha (token->light-csscol :card-text color theme) 0.2)))
(defmethod token->dark-csscol :task-chip-border [_ color theme]
  (if (contains? #{nil :white} color)
    "oklch(50% 0.0315 248)"
    (color/with-alpha (token->dark-csscol :card-text color theme) 0.2)))
(defmethod token->light-csscol :task-chip-icon [_ color theme]
  (if (contains? #{nil :white} color)
    "oklch(74% 0.024853 248)"
    (color/with-alpha (token->light-csscol :card-text color theme) 0.8)))
(defmethod token->dark-csscol :task-chip-icon [_ color theme]
  (if (contains? #{nil :white} color)
    "oklch(62% 0.028346 248)"
    (color/with-alpha (token->dark-csscol :card-text color theme) 0.8)))
(defmethod token->light-csscol :task-completion-done [_ color theme]
  (if (contains? #{nil :white} color)
    "oklch(68% 0.112508 184)"
    (token->light-csscol :card-text color theme)))
(defmethod token->dark-csscol :task-completion-done [_ color theme]
  (if (contains? #{nil :white} color)
    "oklch(68% 0.112508 184)"
    (token->dark-csscol :card-text color theme)))
(defmethod token->light-csscol :task-embed-border [_ color theme]
  (color/shade (token->light-csscol :card-bg color theme) 0.92))
(defmethod token->dark-csscol :task-embed-border [_ color theme]
  (color/tint (token->dark-csscol :card-bg color theme) 0.92))
(defmethod token->light-csscol :task-sidebar-bg [_ color theme]
  (color/tint (token->light-csscol :task-accent color theme) 0.075))
(defmethod token->dark-csscol :task-sidebar-bg [_ color theme]
  (color/with-alpha (token->dark-csscol :task-accent color theme) 0.15))
(defmethod token->light-csscol :task-sidebar-shadow-col [_ color theme]
  (color/with-alpha (token->light-csscol :task-accent color theme) 0.03))
(defmethod token->dark-csscol :task-sidebar-shadow-col [_ color theme]
  (color/with-alpha (token->dark-csscol :task-accent color theme) 0.12))
(defmethod token->light-csscol :wf-shape-fill [_ color theme]
  (if (m/custom-color? theme color)
    (m/csscol theme color)
    (m/fill-outline-csscol theme color)))
(defmethod token->dark-csscol :wf-shape-fill [_ color theme]
  (if (m/custom-color? theme color)
    (m/dark-bg-csscol theme color)
    (or (m/dark-subtle-bg theme color) (color/shade (m/dark-bg-csscol theme color) 0.5))))
(defmethod token->light-csscol :wf-shape-icon [_ color theme]
  (if (m/custom-color? theme color)
    (m/text-csscol theme color)
    (m/stroke-csscol theme color false)))
(defmethod token->dark-csscol :wf-shape-icon [_ color theme]
  (if (m/custom-color? theme color)
    (m/dark-mode-text-csscol theme color)
    (or (m/dark-outline-stroke theme color) (m/dark-bg-csscol theme color))))
(defmethod token->light-csscol :wf-shape-outline-fill [_ color theme]
  (m/fill-outline-csscol theme color))
(defmethod token->dark-csscol :wf-shape-outline-fill [_ color theme]
  (or (m/dark-subtle-bg theme color) (color/shade (m/dark-bg-csscol theme color) 0.5)))
(defmethod token->light-csscol :wf-shape-outline-icon [_ color theme]
  (m/stroke-csscol theme color false))
(defmethod token->dark-csscol :wf-shape-outline-icon [_ color theme]
  (or (m/dark-outline-stroke theme color) (m/dark-fg-csscol theme color)))
(defmethod token->light-csscol :wf-text [_ color theme]
  "oklch(33% 0.029558 248)")
(defmethod token->dark-csscol :wf-text [_ color theme]
  "#FFFFFF")
(defmethod token->light-csscol :wf-placeholder-text [_ color theme]
  "oklch(74% 0.024853 248)")
(defmethod token->dark-csscol :wf-placeholder-text [_ color theme]
  "oklch(62% 0.028346 248)")
(defmethod token->light-csscol :wf-disabled-text [_ color theme]
  "oklch(74% 0.024853 248)")
(defmethod token->dark-csscol :wf-disabled-text [_ color theme]
  "oklch(62% 0.028346 248)")
(defmethod token->light-csscol :wf-label [_ color theme]
  "oklch(47% 0.032202 248)")
(defmethod token->dark-csscol :wf-label [_ color theme]
  "oklch(85% 0.019119 248)")
(defmethod token->light-csscol :wf-element-bg [_ color theme]
  "#FFFFFF")
(defmethod token->dark-csscol :wf-element-bg [_ color theme]
  "oklch(33% 0.029558 248)")
(defmethod token->light-csscol :wf-disabled-element-bg [_ color theme]
  "oklch(98% 0.0025 248)")
(defmethod token->dark-csscol :wf-disabled-element-bg [_ color theme]
  "oklch(40% 0.0333 248)")
(defmethod token->light-csscol :wf-element-border [_ color theme]
  "oklch(74% 0.024853 248)")
(defmethod token->dark-csscol :wf-element-border [_ color theme]
  "oklch(74% 0.024853 248)")
(defmethod token->light-csscol :wf-focused-element-border [_ color theme]
  (m/csscol theme :whimsy-blue))
(defmethod token->dark-csscol :wf-focused-element-border [_ color theme]
  (m/dark-fg-csscol theme :whimsy-blue))
(defmethod token->light-csscol :wf-error-element-border [_ color theme]
  (m/csscol theme :red))
(defmethod token->dark-csscol :wf-error-element-border [_ color theme]
  (m/dark-fg-csscol theme :red))
(defmethod token->light-csscol :wf-disabled-element-border [_ color theme]
  "oklch(85% 0.019119 248)")
(defmethod token->dark-csscol :wf-disabled-element-border [_ color theme]
  "oklch(50% 0.0315 248)")
(defmethod token->light-csscol :wf-colored-element-border [_ color theme]
  (color/with-alpha (m/csscol theme color) 0.36))
(defmethod token->dark-csscol :wf-colored-element-border [_ color theme]
  (color/with-alpha (m/dark-fg-csscol theme color) 0.6))
(defmethod token->light-csscol :wf-subtle-stroke [_ color theme]
  "oklch(85% 0.019119 248)")
(defmethod token->dark-csscol :wf-subtle-stroke [_ color theme]
  "oklch(62% 0.028346 248)")
(defmethod token->light-csscol :wf-subtler-stroke [_ color theme]
  "oklch(92% 0.011467 248)")
(defmethod token->dark-csscol :wf-subtler-stroke [_ color theme]
  "oklch(50% 0.0315 248)")
(defmethod token->light-csscol :wf-slider-bg [_ color theme]
  "oklch(85% 0.019119 248)")
(defmethod token->dark-csscol :wf-slider-bg [_ color theme]
  "oklch(47% 0.032202 248)")
(defmethod token->light-csscol :wf-slider-fg [_ color theme]
  (m/csscol theme color))
(defmethod token->dark-csscol :wf-slider-fg [_ color theme]
  (m/dark-fg-csscol theme color))
(defmethod token->light-csscol :wf-toggle-off-bg [_ color theme]
  "oklch(74% 0.024853 248)")
(defmethod token->dark-csscol :wf-toggle-off-bg [_ color theme]
  "oklch(47% 0.032202 248)")
(defmethod token->light-csscol :wf-toggle-tracker-bg [_ color theme]
  (m/text-csscol theme color))
(defmethod token->dark-csscol :wf-toggle-tracker-bg [_ color theme]
  (m/dark-mode-text-csscol theme color))
(defmethod token->light-csscol :wf-toggle-off-tracker-bg [_ color theme]
  "#FFFFFF")
(defmethod token->dark-csscol :wf-toggle-off-tracker-bg [_ color theme]
  "#FFFFFF")
(defmethod token->light-csscol :wf-toggle-disabled-tracker-bg [_ color theme]
  "oklch(98% 0.0025 248)")
(defmethod token->dark-csscol :wf-toggle-disabled-tracker-bg [_ color theme]
  "oklch(50% 0.0315 248)")
(defmethod token->light-csscol :wf-overlay-opaque [_ color theme]
  (m/csscol theme color))
(defmethod token->dark-csscol :wf-overlay-opaque [_ color theme]
  (m/frame-csscol color theme))
(defmethod token->light-csscol :wf-overlay [_ color theme]
  (color/with-alpha (m/csscol theme color) 0.7))
(defmethod token->dark-csscol :wf-overlay [_ color theme]
  (color/with-alpha (m/frame-csscol color theme) 0.7))
(defmethod token->light-csscol :wf-pattern-bg [_ color theme]
  "#FFFFFF")
(defmethod token->dark-csscol :wf-pattern-bg [_ color theme]
  "oklch(33% 0.029558 248)")
(defmethod token->light-csscol :wf-pattern-fg [_ color theme]
  "oklch(96% 0.00537 248)")
(defmethod token->dark-csscol :wf-pattern-fg [_ color theme]
  "oklch(47% 0.032202 248)")
(defmethod token->light-csscol :link-card-bg [_ color theme]
  "#FFFFFF")
(defmethod token->dark-csscol :link-card-bg [_ color theme]
  "oklch(33% 0.029558 248)")
(defmethod token->light-csscol :link-card-divider [_ color theme]
  "oklch(92% 0.011467 248)")
(defmethod token->dark-csscol :link-card-divider [_ color theme]
  "oklch(40% 0.0333 248)")
(defmethod token->light-csscol :link-card-border [_ color theme]
  "oklch(85% 0.019119 248)")
(defmethod token->dark-csscol :link-card-border [_ color theme]
  "oklch(47% 0.032202 248)")
(defmethod token->light-csscol :link-loading-spinner [_ color theme]
  "oklch(20% 0.0201 248)")
(defmethod token->dark-csscol :link-loading-spinner [_ color theme]
  "#FFFFFF")
(defmethod token->light-csscol :attachment-bg [_ color theme]
  "#FFFFFF")
(defmethod token->dark-csscol :attachment-bg [_ color theme]
  "oklch(33% 0.029558 248)")
(defmethod token->light-csscol :attachment-border [_ color theme]
  (color/shade "#FFFFFF" 0.92))
(defmethod token->dark-csscol :attachment-border [_ color theme]
  "oklch(39% 0.033191 248)")
(defmethod token->light-csscol :attachment-text [_ color theme]
  "oklch(33% 0.029558 248)")
(defmethod token->dark-csscol :attachment-text [_ color theme]
  "#FFFFFF")
(defmethod token->light-csscol :attachment-deleted-text [_ color theme]
  "oklch(62% 0.028346 248)")
(defmethod token->dark-csscol :attachment-deleted-text [_ color theme]
  "oklch(92% 0.011467 248)")
(defmethod token->light-csscol :attachment-info-text [_ color theme]
  "oklch(62% 0.028346 248)")
(defmethod token->dark-csscol :attachment-info-text [_ color theme]
  "oklch(92% 0.011467 248)")
(defmethod token->light-csscol :voting-accent [_ color theme]
  (m/csscol theme (m/accent-key theme color)))
(defmethod token->dark-csscol :voting-accent [_ color theme]
  (m/dark-fg-csscol theme (m/accent-key theme color)))
(defmethod token->light-csscol :voting-accent-bg [_ color theme]
  (m/csscol theme (m/accent-key theme color)))
(defmethod token->dark-csscol :voting-accent-bg [_ color theme]
  (m/dark-bg-csscol theme (m/accent-key theme color)))
(defmethod token->light-csscol :voting-bubble-bg [_ color theme]
  "#FFFFFF")
(defmethod token->dark-csscol :voting-bubble-bg [_ color theme]
  "oklch(33% 0.029558 248)")
(defmethod token->light-csscol :voting-muted [_ color theme]
  "oklch(47% 0.032202 248)")
(defmethod token->dark-csscol :voting-muted [_ color theme]
  "oklch(92% 0.011467 248)")
(defmethod token->light-csscol :voting-divider [_ color theme]
  "oklch(92% 0.011467 248)")
(defmethod token->dark-csscol :voting-divider [_ color theme]
  "oklch(40% 0.0333 248)")
(defmethod token->light-csscol :freehand-stroke [_ color theme]
  (m/csscol theme color))
(defmethod token->dark-csscol :freehand-stroke [_ color theme]
  (m/dark-fg-csscol theme color))
(defmethod token->light-csscol :freehand-marker-stroke [_ color theme]
  (color/with-alpha (m/csscol theme color) 0.3))
(defmethod token->dark-csscol :freehand-marker-stroke [_ color theme]
  (color/with-alpha (m/dark-bg-csscol theme color) 0.3))
(defmethod token->light-csscol :freehand-lasso [_ color theme]
  "oklch(67% 0.184343 301)")
(defmethod token->dark-csscol :freehand-lasso [_ color theme]
  "oklch(67% 0.184343 301)")
(defmethod token->light-csscol :freehand-eraser-overlay [_ color theme]
  "oklch(60% 0.2423 322)")
(defmethod token->dark-csscol :freehand-eraser-overlay [_ color theme]
  "oklch(60% 0.2423 322)")
(defmethod token->light-csscol :frame-bg [_ color theme]
  (if (m/custom-color? theme color)
    (m/csscol theme color)
    (if (= :white color)
      "#FFFFFF"
      (m/level-csscol theme color (if (m/gray-keys color)
                                    4
                                    6)))))
(defmethod token->dark-csscol :frame-bg [_ color theme]
  (if (m/custom-color? theme color)
    (m/dark-bg-csscol theme color)
    (or (m/dark-subtle-bg theme color) (color/shade (m/dark-bg-csscol theme color) 0.6))))
(defmethod token->light-csscol :frame-border [_ color theme]
  (m/csscol theme color))
(defmethod token->dark-csscol :frame-border [_ color theme]
  (m/dark-fg-csscol theme color))
(defmethod token->light-csscol :frame-device [_ color theme]
  "oklch(74% 0.024853 248)")
(defmethod token->dark-csscol :frame-device [_ color theme]
  "oklch(40% 0.0333 248)")
(defmethod token->light-csscol :frame-device-alt [_ color theme]
  "#909FAD")
(defmethod token->dark-csscol :frame-device-alt [_ color theme]
  "oklch(47% 0.032202 248)")
(defmethod token->light-csscol :frame-detail [_ color theme]
  "#8F9EAC")
(defmethod token->dark-csscol :frame-detail [_ color theme]
  "oklch(47% 0.032202 248)")

(defn token->csscol
  "CSS color of `token` for `color` in `theme` (default theme) and color mode."
  [token color theme mode]
  (let [theme (or theme m/default-theme)]
    (if (= :dark mode)
      (token->dark-csscol token color theme)
      (token->light-csscol token color theme))))

(defn token-str
  "\"token/color\" (the form tokens take inside styles)."
  [token color]
  (str (name token) "/" (name color)))

(defn parse-token-str
  "\"token/color[/alpha]\" -> [token color alpha?], or nil."
  [s]
  (when (string? s)
    (let [[token color alpha] (str/split s #"/")]
      (when (and token color)
        (if alpha
          [(keyword token) (keyword color) (parse-double alpha)]
          [(keyword token) (keyword color)])))))

(defn- resolver [->csscol]
  (memoize
   (fn [s theme]
     (if-let [[token color alpha] (parse-token-str s)]
       (let [css (->csscol token color theme)]
         (if alpha (color/with-alpha css alpha) css))
       s))))

(def ^:private light-token-csscol (resolver token->light-csscol))
(def ^:private dark-token-csscol (resolver token->dark-csscol))

(defn light-color-map
  "Canvas color map for light mode: resolves token strings, passes others through."
  [theme]
  (fn [s] (light-token-csscol s theme)))

(defn dark-color-map [theme]
  (fn [s] (dark-token-csscol s theme)))

;; A mention's chip on the canvas (board.object.render): the purple of the
;; original's :ref element (its CSS background and color).
(defmethod token->light-csscol :mention-bg [_ _color _theme] "oklch(72% 0.154803 301 / 15%)")
(defmethod token->dark-csscol :mention-bg [_ _color _theme] "oklch(72% 0.154803 301 / 25%)")
(defmethod token->light-csscol :mention-text [_ _color _theme] "oklch(55% 0.17 301)")
(defmethod token->dark-csscol :mention-text [_ _color _theme] "oklch(80% 0.11 301)")
