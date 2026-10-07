(ns theme.model
  "Themes: a named palette of colors ({:colors {key {:name :css-color
  :dark-text? …}}}) plus a font. A saved theme is merged over the default and
  under the fixed base neutrals. Colors are looked up by key; dark mode uses
  the :dark-* variants or derives them by shifting OKLCH lightness."
  (:require [clojure.string :as str]
            [red.color :as color]
            [uni.core.str-index :as str-index]))

(defn deep-merge [& maps]
  (let [maps (filter identity maps)]
    (if (every? map? maps)
      (apply merge-with deep-merge maps)
      (last maps))))

(def default-theme
  {:font-family "Dinsical"
   :colors {:orange {:name "Orange" :css-color "oklch(71% 0.149045 53)"}
            :dark-purple {:name "Purple" :css-color "#730FC3"}
            :white {:name "White"}
            :light-gray {:name "Smoke"}
            :yellow {:name "Yellow" :css-color "oklch(84% 0.141306 89)" :dark-text? true}
            :default {:name "Slate"}
            :green {:name "Mint" :css-color "oklch(68% 0.112508 184)"}
            :red {:name "Red" :css-color "oklch(60% 0.1775 16)"}
            :blue {:name "Blue" :css-color "oklch(61% 0.148288 249)"}
            :pale-red {:name "Crimson" :css-color "oklch(58% 0.078269 20)"}
            :dark-green {:name "Green" :css-color "oklch(52% 0.092082 184)"}
            :whimsy-blue {:name "Indigo" :css-color "oklch(57% 0.220195 280)"}
            :purple {:name "Pink" :css-color "oklch(60% 0.2423 322)"}
            :silver {:name "Gray"}
            :brown {:name "Brown" :css-color "#897A5F"}}})

;; Neutrals every theme gets, with explicit dark-mode variants.
(def base
  {:colors {:text {:name "Text" :css-color "oklch(33% 0.029558 248)"
                   :dark-bg-css-color "#FFFFFF" :dark-fg-css-color "#FFFFFF"}
            :white {:css-color "#FFFFFF" :dark-text? true
                    :dark-bg-css-color "oklch(33% 0.029558 248)" :dark-fg-css-color "oklch(30% 0.0273 248)"
                    :dark-outline-stroke-css-color "oklch(50% 0.0315 248)"
                    :dark-subtle-bg-css-color "oklch(33% 0.029558 248)"}
            :light-gray {:css-color "oklch(85% 0.019119 248)" :dark-text? true
                         :dark-bg-css-color "oklch(62% 0.028346 248)" :dark-fg-css-color "oklch(62% 0.028346 248)"
                         :dark-subtle-bg-css-color "oklch(47% 0.032202 248)"}
            :silver {:css-color "oklch(62% 0.028346 248)"
                     :dark-bg-css-color "oklch(74% 0.024853 248)" :dark-fg-css-color "oklch(85% 0.019119 248)"
                     :dark-subtle-bg-css-color "oklch(50% 0.0315 248)"}
            :default {:css-color "oklch(47% 0.032202 248)"
                      :dark-bg-css-color "oklch(96% 0.00537 248)" :dark-fg-css-color "#FFFFFF"
                      :dark-subtle-bg-css-color "oklch(62% 0.028346 248)" :dark-dark-text? true}
            :burned-orange {:name "Burned Orange" :css-color "oklch(78% 0.131957 70)"}}})

;; Lighter steps of the neutrals (by level), e.g. for nested frames.
(def neutral-levels
  {:default {2 "oklch(62% 0.028346 248)" 3 "oklch(74% 0.024853 248)" 4 "oklch(85% 0.019119 248)"}
   :silver {2 "oklch(74% 0.024853 248)" 3 "oklch(85% 0.019119 248)" 4 "oklch(92% 0.011467 248)"}
   :light-gray {2 "oklch(92% 0.011467 248)" 3 "oklch(96% 0.00537 248)" 4 "oklch(98% 0.0025 248)"}})

;; Fixed fills and strokes for neutral shapes.
(def neutral-shape-colors
  {:light-gray {:fill "#F2F5F7" :fill-base "#BECDD7" :stroke "oklch(85% 0.019119 248)"}
   :silver {:fill "#E3E8ED" :fill-base "#697DA0" :stroke "oklch(74% 0.024853 248)"}
   :default {:fill "#CED8E0" :fill-base "#0A3C64" :stroke "oklch(62% 0.028346 248)"}})

(def neutral-keys #{:white :light-gray :silver :default})
(def gray-keys #{:light-gray :silver :default})
(def neutral-or-none-keys #{nil :silver :white :default :light-gray})

(defn resolve-theme
  "The effective theme for a saved theme (nil for the default)."
  [saved]
  (update (deep-merge default-theme saved base) :colors
          (fn [colors] (update-vals colors #(update % :dark-text? boolean)))))

(defn custom? [c] (boolean (:custom? c)))
(defn deleted? [c] (boolean (:deleted c)))
(defn theme-color [theme k] (get-in theme [:colors k]))
(defn custom-color? [theme k] (custom? (theme-color theme k)))

(defn csscol
  "CSS color for a color key (strings pass through)."
  ([k] (csscol default-theme k))
  ([theme k]
   (if (keyword? k)
     (or (get-in theme [:colors k :css-color])
         (get-in base [:colors k :css-color])
         (get-in base [:colors :default :css-color]))
     k)))

(defn dark-bg-csscol
  "Dark-mode background variant: explicit, or the color darkened by 0.15 OKLCH lightness."
  [theme k]
  (if (keyword? k)
    (or (get-in base [:colors k :dark-bg-css-color])
        (when-let [c (theme-color theme k)]
          (let [css (:css-color c)] (if (custom? c) css (color/update-oklch-lightness css -))))
        (get-in base [:colors :default :dark-bg-css-color]))
    k))

(defn dark-fg-csscol
  "Dark-mode foreground variant: explicit, or the color lightened by 0.15 OKLCH lightness."
  [theme k]
  (if (keyword? k)
    (or (get-in base [:colors k :dark-fg-css-color])
        (when-let [c (theme-color theme k)]
          (let [css (:css-color c)] (if (custom? c) css (color/update-oklch-lightness css +))))
        (get-in base [:colors :default :dark-fg-css-color]))
    k))

(defn level-csscol [theme k level]
  (or (get-in neutral-levels [k level])
      (some-> (csscol theme k) (color/tint (- 1 (* (dec level) 0.1))))))

(defn dark-outline-stroke [theme k] (get-in theme [:colors k :dark-outline-stroke-css-color]))
(defn dark-subtle-bg [theme k] (get-in theme [:colors k :dark-subtle-bg-css-color]))

(defn dark-text?
  "Whether text on color `k` should be dark."
  [theme k]
  (let [v (get-in theme [:colors k :dark-text?])]
    (if (nil? v)
      (let [b (get-in base [:colors k :dark-text?])]
        (if (nil? b)
          (and (string? k) (.startsWith k "#") (color/dark-text? k))
          (boolean b)))
      (boolean v))))

(defn text-color-key [dark?] (if dark? :text :white))

(defn text-csscol
  "Text color readable on color `k`."
  [theme k]
  (csscol theme (text-color-key (dark-text? theme k))))

(defn dark-mode-dark-text? [theme k]
  (or (boolean (get-in base [:colors k :dark-dark-text?]))
      (let [bg (dark-bg-csscol theme k)] (and (string? bg) (color/dark-text? bg)))))

(defn dark-mode-text-csscol [theme k]
  (if (dark-mode-dark-text? theme k) "oklch(33% 0.029558 248)" "#FFFFFF"))

(defn fill-base-csscol [theme k]
  (or (get-in neutral-shape-colors [k :fill-base]) (csscol theme k)))

(defn fill-outline-csscol [theme k]
  (color/tint (fill-base-csscol theme k) 0.2))

(defn stroke-csscol [theme k no-fill?]
  (or (when (and (= :white k) (not no-fill?)) "oklch(85% 0.019119 248)")
      (get-in neutral-shape-colors [k :stroke])
      (csscol theme k)))

(defn color-pair
  "A compound color key like :white+blue -> [:white :blue]."
  [k]
  (when k
    (let [[a b] (str/split (name k) #"\+" 2)]
      [(keyword a) (when b (keyword b))])))

(defn pair-key [a b]
  (keyword (str (name a) "+" (name (or b a)))))

(defn frame-csscol [k theme]
  (cond (= :default k) "oklch(20% 0.0201 248)"
        (= :white k) "#FFFFFF"
        :else (csscol theme k)))

(defn accent-key
  "Neutral and custom colors get the purple accent."
  [theme k]
  (if (or (contains? neutral-keys k) (custom-color? theme k)) :purple k))

(defn custom-color-keys
  "The keys of the theme's custom colors that aren't deleted, in their order
  (each color's :idx). Original: QGb."
  [theme]
  (->> (:colors theme)
       (filter (fn [[_ c]] (and (custom? c) (not (deleted? c)))))
       (sort-by (comp :idx val))
       (mapv key)))

(defn new-custom-color
  "A custom color after the last one, random unless `base` gives its css
  color. Original: XGb."
  [theme base]
  (let [last-idx (some->> (custom-color-keys theme) peek (theme-color theme) :idx)
        [h s v] [(rand) (+ 0.4 (rand 0.4)) (+ 0.5 (rand 0.4))]]
    (merge {:name "Custom color" :css-color (color/hsv->hex h s v) :dark-text? (color/hsv-dark-text? h s v)
            :custom? true :idx (str-index/key-between last-idx nil)}
           base)))

(defn adopt-colors
  "The saved theme `saved` with the colors `defs` ({key {:css-color …}}, those
  of objects copied from another board) it hasn't got: a color it has by the
  same value stands for it, a color whose key it uses for another color gets a
  key of its own, the rest are added as they are. Returns [saved' mapping], the
  mapping from a key to the key to use where it differs. Original: EHb (with
  AHb and XGb)."
  [saved defs]
  (reduce (fn [[saved mapping] [k def]]
            (let [theme (resolve-theme saved)
                  css (:css-color def)
                  same (when css (some (fn [[ck c]] (when (and (= css (:css-color c)) (not (deleted? c))) ck))
                                       (:colors theme)))]
              (cond
                same [saved (cond-> mapping (not= same k) (assoc k same))]
                (nil? css) [saved mapping]
                (contains? (:colors theme) k)
                (let [k' (keyword (str "custom-" (random-uuid)))]
                  [(assoc-in saved [:colors k'] (new-custom-color theme (-> def (dissoc :idx :name) (assoc :custom? true))))
                   (assoc mapping k k')])
                :else [(assoc-in saved [:colors k] (assoc def :custom? true :idx (:idx (new-custom-color theme nil)))) mapping])))
          [saved {}] defs))

(defn color-name
  "A color's name; a custom color is \"Custom N\" by its place among the
  custom colors. Original: RGb."
  [theme k]
  (let [c (theme-color theme k)]
    (if (custom? c)
      (if-let [i (first (keep-indexed #(when (= k %2) %1) (custom-color-keys theme)))]
        (str "Custom " (inc i))
        (:name c))
      (:name c))))

(def picker-colors
  "The color picker's base colors in order. Original: $W.SGb."
  [:white :light-gray :silver :default :blue :whimsy-blue :dark-purple :purple :green :dark-green :brown
   :pale-red :red :orange :yellow])
