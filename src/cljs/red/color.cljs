(ns red.color
  "CSS color helpers over thi.ng/color: OKLCH literals (the theme palette is
  written as oklch(L% C H)), alpha/tint/shade, and contrast checks."
  (:require [thi.ng.color.core :as col]))

(defn parse-oklch
  "\"oklch(62% 0.148 249)\" or \"oklch(… / 50%)\" -> [L C H alpha] with L and
  alpha in 0..1, or nil."
  [s]
  (when-let [[_ l c h a] (and (string? s)
                              (re-find #"oklch\((\d+(?:\.\d+)?)% (\d+(?:\.\d+)?) (\d+(?:\.\d+)?)(?: / (\d+(?:\.\d+)?)%)?\)" s))]
    (let [[l c h a] (map js/parseFloat [l c h (or a "100")])]
      (when (and (<= 0 l 100) (<= 0 a 100) (not (infinite? c)) (not (infinite? h)))
        [(/ l 100) c h (/ a 100)]))))

(defn oklch->rgb255
  "[L C H] -> [r g b] bytes (gamut-clipped sRGB)."
  [[l c h]]
  (let [h (* h (/ js/Math.PI 180))
        a (* c (js/Math.cos h))
        b (* c (js/Math.sin h))
        l' (+ l (* 0.3963377774 a) (* 0.2158037573 b))
        m' (+ l (* -0.1055613458 a) (* -0.0638541728 b))
        s' (+ l (* -0.0894841775 a) (* -1.291485548 b))
        l3 (* l' l' l')
        m3 (* m' m' m')
        s3 (* s' s' s')]
    (mapv (fn [x]
            (js/Math.round (* 255 (min (max (if (<= x 0.0031308)
                                               (* 12.92 x)
                                               (- (* 1.055 (js/Math.pow x (/ 1 2.4))) 0.055))
                                             0)
                                        1))))
          [(+ (* 4.0767416621 l3) (* -3.3077115913 m3) (* 0.2309699292 s3))
           (+ (* -1.2684380046 l3) (* 2.6097574011 m3) (* -0.3413193965 s3))
           (+ (* -0.0041960863 l3) (* -0.7034186147 m3) (* 1.707614701 s3))])))

(defn- hex-byte [n]
  (str (nth "0123456789ABCDEF" (quot n 16)) (nth "0123456789ABCDEF" (mod n 16))))

(defn rgb255->hex
  "[r g b] + alpha -> \"#RRGGBB\" (\"#RRGGBBAA\" when alpha < 1)."
  [rgb alpha]
  (str "#" (apply str (map hex-byte rgb)) (when (< alpha 1) (hex-byte (js/Math.round (* 255 alpha))))))

(defn oklch->hex [s]
  (let [[_ _ _ alpha :as lcha] (or (parse-oklch s)
                                   (throw (ex-info "Expected a numeric palette OKLCH literal" {:color s})))]
    (rgb255->hex (oklch->rgb255 lcha) alpha)))

(defn- srgb->linear [x]
  (if (<= x 0.04045) (/ x 12.92) (js/Math.pow (/ (+ x 0.055) 1.055) 2.4)))

(defn- linear-rgb->oklab [r g b]
  (let [l (js/Math.cbrt (+ (* 0.4122214708 r) (* 0.5363325363 g) (* 0.0514459929 b)))
        m (js/Math.cbrt (+ (* 0.2119034982 r) (* 0.6806995451 g) (* 0.1073969566 b)))
        s (js/Math.cbrt (+ (* 0.0883024619 r) (* 0.2817188376 g) (* 0.6299787005 b)))]
    [(+ (* 0.2104542553 l) (* 0.793617785 m) (* -0.0040720468 s))
     (+ (* 1.9779984951 l) (* -2.428592205 m) (* 0.4505937099 s))
     (+ (* 0.0259040371 l) (* 0.7827717662 m) (* -0.808675766 s))]))

(defn ->oklch
  "Any CSS color -> [L C H], or nil."
  [s]
  (when s
    (or (some-> (parse-oklch s) (subvec 0 3))
        (when-let [[r g b] (try
                             (let [c (col/css s)] [(col/red c) (col/green c) (col/blue c)])
                             (catch :default _
                               (js/console.warn "Invalid CSS color:" (clj->js s))
                               nil))]
          (let [[l a b] (linear-rgb->oklab (srgb->linear r) (srgb->linear g) (srgb->linear b))]
            [l (js/Math.sqrt (+ (* a a) (* b b))) (mod (* (/ 180 js/Math.PI) (js/Math.atan2 b a)) 360)])))))

(defn ->rgba
  "A thi.ng color for a CSS string (OKLCH literals included)."
  [s]
  (if-let [[l c h a] (parse-oklch s)]
    (let [[r g b] (oklch->rgb255 [l c h])]
      (col/rgba (/ r 255) (/ g 255) (/ b 255) a))
    (col/css s)))

(defn css-str
  "CSS string of a thi.ng color."
  [c]
  (if (satisfies? col/ICSSConvert c)
    @(col/as-css c)
    (do (js/console.error "Unable to convert \"%s\" to color value." c) nil)))

(def named-colors
  {:aliceblue 0xf0f8ff :antiquewhite 0xfaebd7 :aqua 0x00ffff :aquamarine 0x7fffd4 :azure 0xf0ffff
   :beige 0xf5f5dc :bisque 0xffe4c4 :black 0x000000 :blanchedalmond 0xffebcd :blue 0x0000ff
   :blueviolet 0x8a2be2 :brown 0xa52a2a :burlywood 0xdeb887 :cadetblue 0x5f9ea0 :chartreuse 0x7fff00
   :chocolate 0xd2691e :coral 0xff7f50 :cornflowerblue 0x6495ed :cornsilk 0xfff8dc :crimson 0xdc143c
   :cyan 0x00ffff :darkblue 0x00008b :darkcyan 0x008b8b :darkgoldenrod 0xb8860b :darkgray 0xa9a9a9
   :darkgreen 0x006400 :darkkhaki 0xbdb76b :darkmagenta 0x8b008b :darkolivegreen 0x556b2f
   :darkorange 0xff8c00 :darkorchid 0x9932cc :darkred 0x8b0000 :darksalmon 0xe9967a
   :darkseagreen 0x8fbc8f :darkslateblue 0x483d8b :darkslategray 0x2f4f4f :darkturquoise 0x00ced1
   :darkviolet 0x9400d3 :deeppink 0xff1493 :deepskyblue 0x00bfff :dimgray 0x696969
   :dodgerblue 0x1e90ff :firebrick 0xb22222 :floralwhite 0xfffaf0 :forestgreen 0x228b22
   :fuchsia 0xff00ff :gainsboro 0xdcdcdc :ghostwhite 0xf8f8ff :gold 0xffd700 :goldenrod 0xdaa520
   :gray 0x808080 :green 0x008000 :greenyellow 0xadff2f :honeydew 0xf0fff0 :hotpink 0xff69b4
   :indianred 0xcd5c5c :indigo 0x4b0082 :ivory 0xfffff0 :khaki 0xf0e68c :lavender 0xe6e6fa
   :lavenderblush 0xfff0f5 :lawngreen 0x7cfc00 :lemonchiffon 0xfffacd :lightblue 0xadd8e6
   :lightcoral 0xf08080 :lightcyan 0xe0ffff :lightgoldenrodyellow 0xfafad2 :lightgray 0xd3d3d3
   :lightgreen 0x90ee90 :lightpink 0xffb6c1 :lightsalmon 0xffa07a :lightseagreen 0x20b2aa
   :lightskyblue 0x87cefa :lightslategray 0x778899 :lightsteelblue 0xb0c4de :lightyellow 0xffffe0
   :lime 0x00ff00 :limegreen 0x32cd32 :linen 0xfaf0e6 :magenta 0xff00ff :maroon 0x800000
   :mediumaquamarine 0x66cdaa :mediumblue 0x0000cd :mediumorchid 0xba55d3 :mediumpurple 0x9370db
   :mediumseagreen 0x3cb371 :mediumslateblue 0x7b68ee :mediumspringgreen 0x00fa9a
   :mediumturquoise 0x48d1cc :mediumvioletred 0xc71585 :midnightblue 0x191970 :mintcream 0xf5fffa
   :mistyrose 0xffe4e1 :moccasin 0xffe4b5 :navajowhite 0xffdead :navy 0x000080 :oldlace 0xfdf5e6
   :olive 0x808000 :olivedrab 0x6b8e23 :orange 0xffa500 :orangered 0xff4500 :orchid 0xda70d6
   :palegoldenrod 0xeee8aa :palegreen 0x98fb98 :paleturquoise 0xafeeee :palevioletred 0xdb7093
   :papayawhip 0xffefd5 :peachpuff 0xffdab9 :peru 0xcd853f :pink 0xffc0cb :plum 0xdda0dd
   :powderblue 0xb0e0e6 :purple 0x800080 :rebeccapurple 0x663399 :red 0xff0000 :rosybrown 0xbc8f8f
   :royalblue 0x4169e1 :saddlebrown 0x8b4513 :salmon 0xfa8072 :sandybrown 0xf4a460 :seagreen 0x2e8b57
   :seashell 0xfff5ee :sienna 0xa0522d :silver 0xc0c0c0 :skyblue 0x87ceeb :slateblue 0x6a5acd
   :slategray 0x708090 :snow 0xfffafa :springgreen 0x00ff7f :steelblue 0x4682b4 :tan 0xd2b48c
   :teal 0x008080 :thistle 0xd8bfd8 :tomato 0xff6347 :turquoise 0x40e0d0 :violet 0xee82ee
   :wheat 0xf5deb3 :white 0xffffff :whitesmoke 0xf5f5f5 :yellow 0xffff00 :yellowgreen 0x9acd32})

(defn- named->rgba [s]
  (if (= "transparent" s)
    (col/as-rgba (col/css "rgba(0,0,0,0)"))
    (some-> (get named-colors (keyword s)) col/int24 col/as-rgba)))

(defn ->hsva
  "HSVA of any CSS color; white when unparseable."
  [s]
  (try
    (col/as-hsva (or (named->rgba s) (->rgba s)))
    (catch :default _ (col/as-hsva (col/css "#ffffff")))))

(defn dark-hsv?
  "Whether an [h s v] color reads as dark (a saturation-dependent brightness cutoff)."
  [[_ s v]]
  (<= (* 100 v) (+ 5.28529665 (* 112.208327 (js/Math.exp (* 100 s -0.0318933354))))))

(defn transparent? [s]
  (when s (or (= s "transparent") (zero? (col/alpha (->hsva s))))))

(defn hex->hsva [s]
  (when-let [[_ hex] (re-find #"#?([0-9a-fA-F]{6})" s)]
    (col/as-hsva (col/css (str "#" hex)))))

(defn with-alpha
  "CSS color `s` at opacity `a`."
  [s a]
  (when s
    (let [c (or (named->rgba s) (->rgba s))]
      (css-str (col/rgba (col/red c) (col/green c) (col/blue c) a)))))

(defn tint
  "Mixes `s` toward white; amount 1 keeps the color, 0 gives white."
  [s amount]
  (when s
    (let [c (->rgba s)]
      (css-str (col/rgba (- 1 (* amount (- 1 (col/red c))))
                         (- 1 (* amount (- 1 (col/green c))))
                         (- 1 (* amount (- 1 (col/blue c)))))))))

(defn shade
  "Scales `s` toward black; amount 1 keeps the color, 0 gives black."
  [s amount]
  (when s
    (let [c (->rgba s)]
      (css-str (col/rgba (* amount (col/red c)) (* amount (col/green c)) (* amount (col/blue c)))))))

(defn update-oklch-lightness
  "Hex color with OKLCH lightness replaced by (f L 0.15), clamped to 0..1."
  [s f]
  (when-let [[l c h] (->oklch s)]
    (rgb255->hex (oklch->rgb255 [(min (max (f l 0.15) 0) 1) c h]) 1)))

(defn relative-luminance [{:keys [r g b]}]
  (let [lin (fn [x] (if (<= x 0.03928) (/ x 12.92) (js/Math.pow (/ (+ x 0.055) 1.055) 2.4)))]
    (+ (* 0.2126 (lin (/ r 255))) (* 0.7152 (lin (/ g 255))) (* 0.0722 (lin (/ b 255))))))

(defn- int->rgb [n]
  {:r (bit-shift-right (bit-and n 0xff0000) 16) :g (bit-shift-right (bit-and n 0xff00) 8) :b (bit-and n 0xff)})

(defn shadow-alpha
  "Shadow opacity for a background: stronger on lighter colors."
  [s]
  (let [y (relative-luminance (int->rgb @(col/as-int24 (->hsva s))))]
    (+ 0.03 (* 0.13 (- 1 (/ (if (<= y 0.008856) (* 903.3 y) (- (* 116 (js/Math.pow y (/ 1 3))) 16)) 100))))))

(defn contrast-ratio [a b]
  (let [la (relative-luminance a) lb (relative-luminance b)]
    (/ (+ (max la lb) 0.05) (+ (min la lb) 0.05))))

(defn hsva-dark-text?
  "Whether dark text reads better than white on this color."
  [hsva]
  (let [rgb (int->rgb @(col/as-int24 hsva))]
    (> (contrast-ratio rgb {:r 0 :g 0 :b 0}) (* 3 (contrast-ratio rgb {:r 255 :g 255 :b 255})))))

(defn dark-text? [s] (hsva-dark-text? (->hsva s)))

(defn- dark-colors [colors]
  (filter (fn [[_ c]] (dark-hsv? @(->hsva (:css-color c)))) colors))

(defn- light-colors [colors]
  (filter (fn [[_ c]] (not (dark-hsv? @(->hsva (:css-color c))))) colors))

(defn closest-theme-color
  "Key of the theme color nearest `s` (by brightness among dark colors, by hue
  among light ones), or `default` for no/transparent color."
  [theme s default]
  (if (or (not s) (transparent? s))
    default
    (let [[h s' v] @(->hsva s)
          colors (dissoc (:colors theme) :text)]
      (key (first (if (dark-hsv? [h s' v])
                    (sort-by (fn [[_ c]] (js/Math.abs (- v (col/brightness (->hsva (:css-color c)))))) (dark-colors colors))
                    (sort-by (fn [[_ c]] (js/Math.abs (- h (col/hue (->hsva (:css-color c)))))) (light-colors colors))))))))

(defn hsv->hex
  "\"#RRGGBB\" for a hue, saturation and value in 0..1. Original: the css of
  an hsv color (sSa, $Ra)."
  [h s v]
  (let [[r g b] @(col/as-rgba (col/hsva h s v 1))]
    (rgb255->hex (map #(js/Math.round (* 255 %)) [r g b]) 1)))

(defn hsv-dark-text?
  "Whether dark text reads better than white on the hsv color. Original: TSa."
  [h s v]
  (hsva-dark-text? (col/hsva h s v 1)))

(defn parse-hex
  "[h s v] (each in 0..1) for \"#RRGGBB\" (the # is optional), or nil.
  Original: MSa."
  [s]
  (when-let [[_ hex] (and (string? s) (re-find #"^#?([0-9a-fA-F]{6})$" (.trim s)))]
    (let [[h s v] @(col/as-hsva (col/css (str "#" hex)))]
      [h s v])))
