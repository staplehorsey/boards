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
  (:require [red.color :as color]
            [theme.model.token :as token]))

(def neutral?
  "The theme colors that are neutral. Original: zyf."
  #{:white :light-gray :default :silver})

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

(defn lightness
  "The lightness (0 to 1) of the CSS color, nil when it can't be read."
  [css]
  (first (color/->oklch css)))

(defn grey?
  "Whether the color has hardly any chroma. Original: Nyf."
  [css]
  (some-> (color/->oklch css) second (< 0.025)))

(def ^:private neutral-colors
  "What the neutrals are made of: a fill base and an outline color. Original: vHb."
  {:light-gray {:fill-base "#BECDD7" :stroke "oklch(85% 0.019119 248)"}
   :silver {:fill-base "#697DA0" :stroke "oklch(74% 0.024853 248)"}
   :default {:fill-base "#0A3C64" :stroke "oklch(62% 0.028346 248)"}})

(defn- own [theme k] (get-in theme [:colors k :css-color]))

(defn- fill-base [theme k] (or (get-in neutral-colors [k :fill-base]) (own theme k)))

(def candidates
  "The colors a theme color offers, by what they are for. Original: Gz, Hz, Yxf, kyf."
  {:own (fn [theme k] (own theme k))
   :tint (fn [theme k] (some-> (fill-base theme k) (color/tint 0.2)))
   :outline (fn [theme k]
              (if (= :white k)
                "oklch(85% 0.019119 248)"
                (or (get-in neutral-colors [k :stroke]) (own theme k))))
   :sticky-fill (fn [theme k] (token/token->csscol :sticky-fill k theme :light))
   :frame-bg (fn [theme k] (token/token->csscol :frame-bg k theme :light))
   :table-cell-bg (fn [theme k] (token/token->csscol :table-cell-bg k theme :light))})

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

(defn palette-keys
  "The keys of the theme's colors in its palette order. Original: TGb."
  [theme]
  (let [present (set (keys (:colors theme)))]
    (remove skipped (concat (filter present order)
                            (sort (remove (set order) present))))))

(defn match
  "The theme color nearest the CSS color `css` by the candidates `cands` (names in
  `candidates`), among `keys` (all the palette's by default): {:key :candidate :distance
  :idx}, nil when `css` can't be read. The nearest of all candidates wins, on a tie the
  later color."
  ([theme css cands] (match theme css cands (palette-keys theme)))
  ([theme css cands keys]
   (when-let [input (lab css)]
     (some->> (keep (fn [c] (some-> (best theme input keys (candidates c)) (conj c))) cands)
              seq
              (sort-by (fn [[d i _]] [(js/Math.round (* d 1e12)) (- i)]))
              first
              (#(let [[d i k c] %] {:key k :candidate c :distance d :idx i}))))))

(defn nearest
  "The key of the theme's color nearest the CSS color `css` for `role` (:fill,
  :stroke or :text), nil when `css` can't be read. A grey takes any of the theme's
  colors, anything with colour only those that are not neutral."
  [theme css role]
  (let [keys (palette-keys theme)]
    (:key (match theme css (roles role) (if (grey? css) keys (remove neutral? keys))))))

(defn shape-style
  "The color and deco a shape filled with `css` takes, as {:key :deco}: its fill's own
  color, or the outline's when that is nearer, and only an outline when the fill is light
  (a lightness of 0.9 or more). Original: GYf."
  [theme css]
  (when-let [{:keys [key candidate]} (match theme css (if (some-> (lightness css) (>= 0.9)) [:tint] [:own :tint]))]
    {:key key :deco (if (= :own candidate) :fill :outline)}))

(defn sticker-style
  "The color of a sticky note of `css`, as {:key ..}: the nearest by the sticky fill and
  the color's own and tint; a grey takes only a neutral color. Original: Zyf."
  [theme css]
  (if (grey? css)
    (match theme css [:sticky-fill :own :tint] (filter neutral? (palette-keys theme)))
    (match theme css [:sticky-fill :own :tint])))

(defn look
  "The color, deco and whether it has no fill of a shape drawn with the CSS colors `fill` and
  `stroke` (nil for none): the fill's nearest color (the stroke's without a fill), outlined
  or dashed when it has a stroke, else filled; white and outlined when it has neither.
  `grey-aware?`: whether a grey takes any color and anything else only colors that aren't
  neutral. Original: fzf with Xyf and $yf."
  [theme {:keys [fill stroke dashed?]} grey-aware?]
  (let [key-of (fn [css role]
                 (if grey-aware?
                   (nearest theme css role)
                   (:key (match theme css (roles role)))))]
    (cond
      stroke {:color (key-of (or fill stroke) (if fill :fill :stroke)) :deco (if dashed? :dashes :outline) :no-fill? (nil? fill)}
      fill {:color (key-of fill :fill) :deco :fill :no-fill? false}
      :else {:color :white :deco :outline :no-fill? true})))
