(ns board.clipboard.apps.palette
  "Matching a CSS color of another app to the nearest color of the board's theme,
  as the original does for pasted drawings of Excalidraw (and the other apps):
  the squared distance in (L, C cos H, C sin H) of OKLCH between the color and each
  of the theme's, by candidate colors that differ with what the color is for (a
  fill takes a color's own and its 20% tint, a stroke its own and its outline
  color, text its own); a grey takes any of the theme's colors, anything with
  colour only those that are not neutral; on a tie the later color wins.
  Original: Xxf with Tyf, Syf, Uyf, Xyf and $yf (main.js:258019-258090), Gz, Hz
  and yHb (main.js:196126-196138, 431855), checked against the reference on 426
  colors."
  (:require [red.color :as color]))

(def ^:private neutral? #{:white :light-gray :default :silver})

(def ^:private order
  "The theme's colors in the order of its palette (the index that breaks ties). Original: RQl."
  [:orange :dark-purple :white :light-gray :yellow :default :green :red :blue :pale-red :dark-green
   :whimsy-blue :purple :silver :brown])

(def ^:private skipped
  "Keys of the theme that are not palette colors for this: its text and the burned orange."
  #{:text :burned-orange})

(defn- lab
  "[L a b] of the CSS color, nil when it can't be read."
  [css]
  (when-let [[l c h] (color/->oklch css)]
    (let [r (* h (/ js/Math.PI 180))]
      [l (* c (js/Math.cos r)) (* c (js/Math.sin r))])))

(defn- grey? [css]
  (some-> (color/->oklch css) second (< 0.025)))

(def ^:private neutral-colors
  "What the neutrals are made of: a fill base and an outline color. Original: vHb."
  {:light-gray {:fill-base "#BECDD7" :stroke "oklch(85% 0.019119 248)"}
   :silver {:fill-base "#697DA0" :stroke "oklch(74% 0.024853 248)"}
   :default {:fill-base "#0A3C64" :stroke "oklch(62% 0.028346 248)"}})

(defn- own [theme k] (get-in theme [:colors k :css-color]))

(defn- fill-base [theme k] (or (get-in neutral-colors [k :fill-base]) (own theme k)))

(def candidates
  "The colors a theme color offers, by what they are for. Original: Gz, Hz, Yxf."
  {:own (fn [theme k] (own theme k))
   :tint (fn [theme k] (some-> (fill-base theme k) (color/tint 0.2)))
   :outline (fn [theme k]
              (if (= :white k)
                "oklch(85% 0.019119 248)"
                (or (get-in neutral-colors [k :stroke]) (own theme k))))})

(def roles
  {:fill [:own :tint]
   :stroke [:own :outline]
   :text [:own]})

(defn- best
  "[distance index key] of the theme color nearest `input` among `keys` by candidate `f`."
  [theme input keys f]
  (reduce (fn [best [i k]]
            (if-let [v (some-> (f theme k) lab)]
              (let [d (reduce + (map (fn [a b] (let [x (- a b)] (* x x))) input v))]
                ;; The later color wins a tie.
                (if (or (nil? best) (<= d (+ (first best) 1e-12))) [d i k] best))
              best))
          nil (map-indexed vector keys)))

(defn nearest
  "The key of the theme's color nearest the CSS color `css` for `role` (:fill,
  :stroke or :text), nil when `css` can't be read."
  [theme css role]
  (when-let [input (lab css)]
    (let [present (set (keys (:colors theme)))
          all (remove skipped (concat (filter present order)
                                      (sort (remove (set order) present))))
          keys (if (grey? css) all (remove neutral? all))
          found (keep #(best theme input keys (candidates %)) (roles role))]
      (some-> (seq found) (->> (sort-by (fn [[d i _]] [(js/Math.round (* d 1e12)) (- i)])) first) (nth 2)))))
