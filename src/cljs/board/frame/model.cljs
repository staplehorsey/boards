(ns board.frame.model
  "Frames by frame type: plain sections and device frames (window, phones,
  tablets, watch), their sizes, screen insets, status bars and keyboards.
  Original: board.frame.model and board.wireframe.frame.state's frame list
  (SHb, THb, UHb, PM, UZc, aQm, RZc, Wzf, a7h; main.js:432840-432910,
  446119, 446176, 474263).")

(defn frame-type [object] (get-in object [:data :frame-type]))

(defn landscape?
  "Original: OHb."
  [object]
  (= :landscape (get-in object [:data :orientation] :portrait)))

(def screen-insets
  "The screen's insets in each device frame. Original: SHb."
  {:iphone-14 {:left 20 :top 20 :right 20 :bottom 20}
   :iphone-x {:left 24 :top 24 :right 24 :bottom 24}
   :iphone-8 {:left 24 :top 108 :right 24 :bottom 112}
   :desktop {:left 0 :top 36 :right 0 :bottom 0}
   :ipad {:left 56 :top 112 :right 56 :bottom 112}
   :android-tablet {:left 48 :top 132 :right 48 :bottom 132}
   :android {:left 20 :top 60 :right 20 :bottom 52}
   :apple-watch {:left 28 :top 104 :right 28 :bottom 104}})

(defn frame-insets
  "A frame's screen insets, turned for landscape. Original: THb."
  [object]
  (let [i (get screen-insets (frame-type object))]
    (if (landscape? object)
      {:top (:right i) :right (:bottom i) :bottom (:left i) :left (:top i)}
      i)))

(defn content-rect
  "A frame's rect inside its screen insets. Original: UHb (Bq)."
  [object]
  (let [{:keys [left top right bottom] :or {left 0 top 0 right 0 bottom 0}} (frame-insets object)
        {:keys [x y width height]} (get-in object [:data :rect])]
    {:x (+ x left) :y (+ y top) :width (- width left right) :height (- height top bottom)}))

(def frame-sizes
  "Device frames' sizes. Original: PM."
  {:desktop {:width 1200 :height 836}
   :iphone-14 {:width 432 :height 892}
   :iphone-x {:width 424 :height 860}
   :iphone-8 {:width 424 :height 888}
   :ipad {:width 880 :height 1248}
   :android {:width 400 :height 832}
   :android-tablet {:width 864 :height 1284}
   :apple-watch {:width 240 :height 432}})

(def corner-radii
  "Device frames' outer corner radii. Original: UZc."
  {:iphone-14 78 :iphone-x 64 :iphone-8 75 :desktop 4 :ipad 50 :android 43})

(defn iphone-14-screen-radius
  "Original: VZc."
  []
  (- (corner-radii :iphone-14) (get-in screen-insets [:iphone-14 :top])))

(def ^:private min-sizes
  "Original: aQm."
  {:desktop {:width 72 :height 40}
   :plain {:width 4 :height 4}})

(defn min-size
  "The smallest a frame resizes to (device frames keep their size).
  Original: ux for frames."
  [object]
  (let [t (frame-type object)
        s (or (get min-sizes t) (get frame-sizes t))]
    (if (landscape? object) {:width (:height s) :height (:width s)} s)))

(def frame-types
  "The frame picker's entries by frame type. Original: Wzf."
  {:desktop {:name "Window" :icon :frame-browser-20 :aliases ["browser"]
             :data {:frame-type :desktop :rect {:width 1080 :height 960}}}
   :android-tablet {:icon :device-android-tablet-24 :name "Android Tablet"
                    :data {:text "Android Tablet" :frame-type :android-tablet :rect (frame-sizes :android-tablet)}}
   :ipad {:icon :device-apple-ipad-20 :name "Tablet"
          :data {:frame-type :ipad :status-bar :default :rect (frame-sizes :ipad)}}
   :apple-watch {:icon :device-apple-watch-20 :name "Watch"
                 :data {:frame-type :apple-watch :rect (frame-sizes :apple-watch)}}
   :iphone-8 {:icon :iphone-20 :name "Phone" :aliases ["mobile" "ios"]
              :data {:frame-type :iphone-8 :status-bar :default :rect (frame-sizes :iphone-8)}}
   :iphone-x {:icon :iphone-x-20 :name "iPhone" :aliases ["mobile" "ios"]
              :data {:frame-type :iphone-x :status-bar :default :rect (frame-sizes :iphone-x)}}
   :iphone-14 {:icon :device-apple-iphone-island-20 :name "iPhone" :aliases ["mobile" "ios" "phone"]
               :data {:frame-type :iphone-14 :status-bar :default :rect (frame-sizes :iphone-14)}}
   :plain {:name "Plain" :icon :obj-square-outline-20
           :data {:frame-type :plain :rect {:width 960 :height 600}}}
   :android {:icon :device-android-phone-20 :name "Android" :aliases ["mobile" "phone"]
             :data {:frame-type :android :status-bar :default :rect (frame-sizes :android)}}})

(def picker-frames
  "The frames the wireframe frame picker offers, in order. Original: a7h
  ($Zm)."
  (mapv #(assoc (frame-types %) :key %) [:plain :desktop :iphone-14 :android :ipad :apple-watch]))

;; ---------------------------------------------------------------------------
;; Clipping children

(defn filled?
  "Whether a frame is drawn filled rather than outlined: its decoration,
  filled by default (a section's is :outline). Original: ix with
  deco-default (Cwb) for :frame."
  [object]
  (= :fill (get-in object [:data :style :deco] :fill)))

(defn clip-rect
  "The rect a frame clips its children to: a device's screen; a plain frame's
  inside of its outline (or its filled rect) unless it doesn't clip.
  Original: clip-rect (cji)."
  [object]
  (if (contains? #{nil :plain} (frame-type object))
    (when (get-in object [:data :clip-content] true)
      (let [{:keys [x y width height] :as r} (get-in object [:data :rect])]
        (if (filled? object)
          r
          {:x (+ x 1) :y (+ y 1) :width (max 0 (- width 2)) :height (max 0 (- height 2))})))
    (content-rect object)))

(defn- rounded-rect-data
  "SVG path data of a rounded rect, as paper.js builds it."
  [{:keys [x y width height]} r]
  (let [k (* r (- 1 0.5522847498))
        right (+ x width) bottom (+ y height)]
    (str "M" x "," (- bottom r)
         "C" x "," (- bottom k) " " (+ x k) "," bottom " " (+ x r) "," bottom
         "H" (- right r)
         "C" (- right k) "," bottom " " right "," (- bottom k) " " right "," (- bottom r)
         "V" (+ y r)
         "C" right "," (+ y k) " " (- right k) "," y " " (- right r) "," y
         "H" (+ x r)
         "C" (+ x k) "," y " " x "," (+ y k) " " x "," (+ y r) "Z")))

(defn children-clip-path
  "The rounded screen an iPhone 14 also clips its children to, as SVG path
  data offset by `origin`. Original: children-clip-path (kch)."
  [object {ox :x oy :y}]
  (when (= :iphone-14 (frame-type object))
    (let [{:keys [x y width height]} (content-rect object)
          r (iphone-14-screen-radius)]
      (rounded-rect-data {:x (- x 2 ox) :y (- y 2 oy) :width (+ width 4) :height (+ height 4)}
                         (min r (/ (+ width 4) 2) (/ (+ height 4) 2))))))

;; ---------------------------------------------------------------------------
;; Status bars and keyboards drawn in device frames. Original: RZc.

(defn- bar
  [key paths dark-paths sizes & {:as more}]
  (merge {:key key :value :default :image-paths paths :dark-image-paths dark-paths :image-sizes sizes :overlay? true}
         more))

(defn- device-images
  [status-bar status-bar-dark status-bar-size keyboard keyboard-dark keyboard-size
   keyboard-landscape keyboard-landscape-dark keyboard-landscape-size & [status-landscape status-landscape-dark status-landscape-size]]
  [(bar :status-bar
        (cond-> {:default status-bar} status-landscape (assoc [:landscape :default] status-landscape))
        (cond-> {:default status-bar-dark} status-landscape-dark (assoc [:landscape :default] status-landscape-dark))
        (cond-> {:default status-bar-size} status-landscape-size (assoc [:landscape :default] status-landscape-size)))
   (bar :keyboard
        {:default keyboard [:landscape :default] keyboard-landscape}
        {:default keyboard-dark [:landscape :default] keyboard-landscape-dark}
        {:default keyboard-size [:landscape :default] keyboard-landscape-size}
        :align :bottom)])

(def frame-images
  "The images a device frame shows by its data (:status-bar, :keyboard),
  in drawing order."
  {:iphone-14 (device-images "s/images/status-bar-iphone14.svg" "s/images/status-bar-iphone14-dark.svg" {:width 392 :height 60}
                             "s/images/keyboard-iphone14.svg" "s/images/keyboard-iphone14-dark.svg" {:width 392 :height 290}
                             "s/images/keyboard-iphone14-landscape.svg" "s/images/keyboard-iphone14-landscape-dark.svg" {:width 852 :height 172})
   :iphone-x (device-images "s/images/status-bar-iphonex.svg" "s/images/status-bar-iphonex-dark.svg" {:width 376 :height 44}
                            "s/images/keyboard-iphone-x.svg" "s/images/keyboard-iphone-x-dark.svg" {:width 376 :height 292}
                            "s/images/keyboard-iphone-x-landscape.svg" "s/images/keyboard-iphone-x-landscape-dark.svg" {:width 812 :height 172})
   :iphone-8 (device-images "s/images/status-bar-iphone8.svg" "s/images/status-bar-iphone8-dark.svg" {:width 376 :height 20}
                            "s/images/keyboard-iphone8.svg" "s/images/keyboard-iphone8-dark.svg" {:width 376 :height 216}
                            "s/images/keyboard-iphone-8-landscape.svg" "s/images/keyboard-iphone-8-landscape-dark.svg" {:width 668 :height 156})
   :ipad (device-images "s/images/status-bar-ipad.svg" "s/images/status-bar-ipad-dark.svg" {:width 768 :height 20}
                        "s/images/keyboard-ipad-portrait.svg" "s/images/keyboard-ipad-portrait-dark.svg" {:width 768 :height 313}
                        "s/images/keyboard-ipad-landscape.svg" "s/images/keyboard-ipad-landscape-dark.svg" {:width 1024 :height 398}
                        "s/images/status-bar-ipad-landscape.svg" "s/images/status-bar-ipad-landscape-dark.svg" {:width 1024 :height 20})
   :android (device-images "s/images/status-bar-android.svg" "s/images/status-bar-android-dark.svg" {:width 360 :height 24}
                           "s/images/keyboard-android.svg" "s/images/keyboard-android-dark.svg" {:width 360 :height 224}
                           "s/images/keyboard-android-landscape.svg" "s/images/keyboard-android-landscape-dark.svg" {:width 720 :height 192}
                           "s/images/status-bar-android-landscape.svg" "s/images/status-bar-android-landscape-dark.svg" {:width 720 :height 24})})

(def resource-paths
  "Image paths to their content-hashed file names. Original: rrn."
  {"s/images/keyboard-ipad-portrait-dark.svg" "s/images/keyboard-ipad-portrait-dark_4caadaf2c07cbc594bc8474670624327.svg"
   "s/images/keyboard-iphone-x-landscape-dark.svg" "s/images/keyboard-iphone-x-landscape-dark_e0c25a55a564df16f3b8d4e5e5c2af2d.svg"
   "s/images/keyboard-iphone8.svg" "s/images/keyboard-iphone8_0622df83c43d58708481e500a1bd2d97.svg"
   "s/images/status-bar-android-landscape-dark.svg" "s/images/status-bar-android-landscape-dark_692ff4c1a3b1b84eb910a7efc69332f4.svg"
   "s/images/keyboard-iphone-x-landscape.svg" "s/images/keyboard-iphone-x-landscape_a5a6ca23f76353597b9e7354f6fb3453.svg"
   "s/images/status-bar-iphone8-dark.svg" "s/images/status-bar-iphone8-dark_6de1b5ae460d847660ec45c37e43e5fd.svg"
   "s/images/status-bar-android-landscape.svg" "s/images/status-bar-android-landscape_b67ad529b299bf11db5d089882efa928.svg"
   "s/images/keyboard-iphone-x-dark.svg" "s/images/keyboard-iphone-x-dark_cd88e55a65a8fda20c080be79f302323.svg"
   "s/images/keyboard-iphone14-landscape-dark.svg" "s/images/keyboard-iphone14-landscape-dark_326077cf7fae8d283bb21a70ab3afa88.svg"
   "s/images/keyboard-ipad-portrait.svg" "s/images/keyboard-ipad-portrait_a3b3215856a412f89ae1a8b0117edef6.svg"
   "s/images/status-bar-ipad-landscape-dark.svg" "s/images/status-bar-ipad-landscape-dark_c0f345464379874d9663dd5223605159.svg"
   "s/images/keyboard-android.svg" "s/images/keyboard-android_a96557c5a9e0ad96b17c7a334300cf4c.svg"
   "s/images/status-bar-android.svg" "s/images/status-bar-android_6856e9aa9d71bcb27b782d1abe599b29.svg"
   "s/images/keyboard-ipad-landscape-dark.svg" "s/images/keyboard-ipad-landscape-dark_4e02a60db269b0475d91368abb7dff77.svg"
   "s/images/keyboard-android-landscape.svg" "s/images/keyboard-android-landscape_43d7f8ab7258b7e6c508724c829ec238.svg"
   "s/images/keyboard-ipad-landscape.svg" "s/images/keyboard-ipad-landscape_b7e40b7f24204dc4378d603f7b604d58.svg"
   "s/images/status-bar-iphone14-dark.svg" "s/images/status-bar-iphone14-dark_e529779fc9eb8547e747e355925aa5ff.svg"
   "s/images/status-bar-ipad.svg" "s/images/status-bar-ipad_d5f744af8895dd4562d3b6501b72cd14.svg"
   "s/images/keyboard-iphone-8-landscape.svg" "s/images/keyboard-iphone-8-landscape_bb1c288d79d41ca413f13018acba8940.svg"
   "s/images/status-bar-iphonex.svg" "s/images/status-bar-iphonex_0a0c0fe7fb8496298cbafa122cac6cd4.svg"
   "s/images/keyboard-iphone14-landscape.svg" "s/images/keyboard-iphone14-landscape_9446c1827534648106438c0feed70330.svg"
   "s/images/keyboard-iphone14-dark.svg" "s/images/keyboard-iphone14-dark_50292f3c4130e4080ba02fc72f83c76e.svg"
   "s/images/status-bar-ipad-landscape.svg" "s/images/status-bar-ipad-landscape_765d158decd0b162edac7b62e8fc9459.svg"
   "s/images/keyboard-iphone-x.svg" "s/images/keyboard-iphone-x_2201e8255dc27ae8aa3df920e633bba9.svg"
   "s/images/status-bar-android-dark.svg" "s/images/status-bar-android-dark_998a6b9a96564c8bffb64559bf2b1048.svg"
   "s/images/keyboard-iphone14.svg" "s/images/keyboard-iphone14_5bcfa398ff65b27aa3f5cbe111f9097c.svg"
   "s/images/status-bar-iphone8.svg" "s/images/status-bar-iphone8_1a4fa58f0ee0d4001abda294ef5e9b92.svg"
   "s/images/keyboard-iphone8-dark.svg" "s/images/keyboard-iphone8-dark_c106f31c6f5649d940c8f2746b0a421f.svg"
   "s/images/keyboard-android-dark.svg" "s/images/keyboard-android-dark_105eb6650cf05daced1f84e31567b8b3.svg"
   "s/images/status-bar-ipad-dark.svg" "s/images/status-bar-ipad-dark_4f7ff268f97299fe8c4781e5b47122c8.svg"
   "s/images/status-bar-iphonex-dark.svg" "s/images/status-bar-iphonex-dark_4f7c4c34b8a52360505377646a690a37.svg"
   "s/images/status-bar-iphone14.svg" "s/images/status-bar-iphone14_701c86c3439ec50f1fd33f321106b077.svg"
   "s/images/keyboard-android-landscape-dark.svg" "s/images/keyboard-android-landscape-dark_b031fffd1b9bfde67e9ccb02215af76b.svg"
   "s/images/keyboard-iphone-8-landscape-dark.svg" "s/images/keyboard-iphone-8-landscape-dark_30c5996879692accf6c793300715d861.svg"})

(defn resource-url
  "The URL of image `path` on this origin. Original: E_c."
  [path]
  (when-let [p (get resource-paths path)]
    (str (.. js/window -location -origin) "/" p)))

;; ---------------------------------------------------------------------------
;; The context bar's controls of device frames. Original: RZc (the controls
;; per frame type), with ux (the size a frame resets to) and nch (the value).

(defn frame-size
  "The size a device frame has in its orientation. Original: ux (aQm)."
  [object]
  (when-let [{:keys [width height]} (frame-sizes (frame-type object))]
    (if (landscape? object) {:width height :height width} {:width width :height height})))

(defn- device-controls
  [status-icon orientation-icon portrait-only?]
  [(cond-> {:key :status-bar :value :default :icon status-icon :tooltip "Status Bar"}
     portrait-only? (assoc :portrait-only? true))
   (cond-> {:key :keyboard :value :default :icon :keyboard-20 :tooltip "Keyboard"}
     portrait-only? (assoc :portrait-only? true))
   {:key :orientation :value :portrait :default? true :reset-size? true :icon orientation-icon :tooltip "Portrait"}
   {:key :orientation :value :landscape :reset-size? true :icon orientation-icon
    :icon-style {:transform "rotate(-90deg)"} :tooltip "Landscape"}])

(def frame-controls
  "The buttons of the context bar for each device frame type: status bar and
  keyboard toggles (phones show them in portrait only), portrait and
  landscape. Original: RZc."
  {:iphone-14 (device-controls :device-status-bar-ios-20 :device-apple-iphone-island-20 true)
   :iphone-x (device-controls :device-status-bar-ios-20 :iphone-x-20 true)
   :iphone-8 (device-controls :device-status-bar-ios-20 :iphone-20 true)
   :ipad (device-controls :device-status-bar-ios-20 :device-apple-ipad-20 false)
   :android (device-controls :device-status-bar-android-20 :device-android-phone-20 false)})

(defn control-value
  "What `object` has for control `item`: its data, else the item's value when
  that is the default. Original: nch."
  [object {:keys [key value default?]}]
  (or (get-in object [:data key]) (when default? value)))
