;; Generated from the original's svg data (DWg, FWg, IWg); keep as is.
(ns board.freehand.views.pens
  "The pictures of the pen, highlighter and eraser on the freehand toolbar.
  Original: DWg, FWg, IWg (main.js:312530-312550)."
  (:require [board.freehand.state]
            [red.color]
            [uni.core :refer [cx]]
            [uni.flow :refer [<sub]]))

(defn pen
  "Original: DWg."
  [attrs]
  (let [color (<sub :board.freehand.state/active-css-color :freehand/pen)]
    [:svg (merge {:width "100" :height "37" :viewBox "0 0 100 37" :fill :none} attrs)
     [:g {:clip-path "url(#clip0_7742_77128)"}
      [:path {:d "M99.6495 17.9443C98.3463 17.2077 95.5204 16 91 16V21C95.5204 21 98.3463 19.7923 99.6495 19.0557C100.111 18.7948 100.111 18.2052 99.6495 17.9443Z" :fill color}]
      [:g {:filter "url(#filter0_i_7742_77128)"}
       [:path {:d "M69 12H74C74.5523 12 75 12.4477 75 13V24C75 24.5523 74.5523 25 74 25H69V12Z" :fill "white"}]
       [:path {:d "M69 12H74C74.5523 12 75 12.4477 75 13V24C75 24.5523 74.5523 25 74 25H69V12Z" :fill "url(#paint0_linear_7742_77128)"}]]
      [:path {:d "M0 10H67.5C68.3284 10 69 10.6716 69 11.5V25.5C69 26.3284 68.3284 27 67.5 27H0V10Z" :fill "white"}]
      [:path {:d "M0 10H67.5C68.3284 10 69 10.6716 69 11.5V25.5C69 26.3284 68.3284 27 67.5 27H0V10Z" :fill "url(#paint1_linear_7742_77128)"}]
      [:rect {:x "61" :y "10" :width "5" :height "17" :fill color}]
      [:g {:filter "url(#filter1_i_7742_77128)"}
       [:path {:d "M75 13L90.343 14.9179C90.7183 14.9648 91 15.2838 91 15.6621V21.3379C91 21.7162 90.7183 22.0352 90.343 22.0821L75 24V13Z" :fill "white"}]
       [:path {:d "M75 13L90.343 14.9179C90.7183 14.9648 91 15.2838 91 15.6621V21.3379C91 21.7162 90.7183 22.0352 90.343 22.0821L75 24V13Z" :fill "url(#paint2_linear_7742_77128)"}]]]
     [:defs
      [:filter#filter0_i_7742_77128 {:x "69" :y "12" :width "7" :height "13" :filterUnits "userSpaceOnUse" :color-interpolation-filters "sRGB"}
       [:feFlood {:flood-opacity "0" :result "BackgroundImageFix"}]
       [:feBlend {:mode "normal" :in "SourceGraphic" :in2 "BackgroundImageFix" :result "shape"}]
       [:feColorMatrix {:in "SourceAlpha" :type "matrix" :values "0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 127 0" :result "hardAlpha"}]
       [:feOffset {:dx "1"}]
       [:feGaussianBlur {:stdDeviation "0.5"}]
       [:feComposite {:in2 "hardAlpha" :operator "arithmetic" :k2 "-1" :k3 "1"}]
       [:feColorMatrix {:type "matrix" :values "0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0.03 0"}]
       [:feBlend {:mode "normal" :in2 "shape" :result "effect1_innerShadow_7742_77128"}]]
      [:filter#filter1_i_7742_77128 {:x "75" :y "13" :width "17" :height "11" :filterUnits "userSpaceOnUse" :color-interpolation-filters "sRGB"}
       [:feFlood {:flood-opacity "0" :result "BackgroundImageFix"}]
       [:feBlend {:mode "normal" :in "SourceGraphic" :in2 "BackgroundImageFix" :result "shape"}]
       [:feColorMatrix {:in "SourceAlpha" :type "matrix" :values "0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 127 0" :result "hardAlpha"}]
       [:feOffset {:dx "1"}]
       [:feGaussianBlur {:stdDeviation "0.5"}]
       [:feComposite {:in2 "hardAlpha" :operator "arithmetic" :k2 "-1" :k3 "1"}]
       [:feColorMatrix {:type "matrix" :values "0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0.03 0"}]
       [:feBlend {:mode "normal" :in2 "shape" :result "effect1_innerShadow_7742_77128"}]]
      [:linearGradient#paint0_linear_7742_77128 {:x1 "72" :y1 "12" :x2 "72" :y2 "25" :gradientUnits "userSpaceOnUse"}
       [:stop {:stop-color "white"}]
       [:stop {:offset "0.135417" :stop-color "white"}]
       [:stop {:offset "0.276042" :stop-color "#E3E8EC"}]
       [:stop {:offset "0.708333" :stop-color "white"}]
       [:stop {:offset "0.854167" :stop-color "#EDF0F3"}]]
      [:linearGradient#paint1_linear_7742_77128 {:x1 "47" :y1 "10" :x2 "47" :y2 "27" :gradientUnits "userSpaceOnUse"}
       [:stop {:stop-color "white"}]
       [:stop {:offset "0.135417" :stop-color "white"}]
       [:stop {:offset "0.276042" :stop-color "#E3E8EC"}]
       [:stop {:offset "0.708333" :stop-color "white"}]
       [:stop {:offset "0.854167" :stop-color "#EDF0F3"}]]
      [:linearGradient#paint2_linear_7742_77128 {:x1 "83" :y1 "13" :x2 "83" :y2 "24" :gradientUnits "userSpaceOnUse"}
       [:stop {:stop-color "white"}]
       [:stop {:offset "0.135417" :stop-color "white"}]
       [:stop {:offset "0.276042" :stop-color "#E3E8EC"}]
       [:stop {:offset "0.708333" :stop-color "white"}]
       [:stop {:offset "0.854167" :stop-color "#EDF0F3"}]]
      [:clipPath#clip0_7742_77128
       [:rect {:width "100" :height "37" :fill "white"}]]]]))

(defn marker
  "Original: FWg."
  [attrs]
  (when-let [color (<sub :board.freehand.state/active-css-color :freehand/marker)]
    [:svg (merge {:width "121" :height "46" :viewBox "0 0 121 36" :fill :none :class "us-1d98c6ac"} attrs)
     [:g {:filter "url(#filter0_d_7742_77134)"}
      [:path {:d "M119.571 12.9047L106 12V23L116.415 22.0532C116.776 22.0203 117.091 21.7947 117.238 21.4634L120.418 14.3087C120.701 13.6734 120.265 12.951 119.571 12.9047Z" :fill color}]
      [:mask#mask0_7742_77134 {:class (cx "us-abe310fa") :maskUnits "userSpaceOnUse" :x "106" :y "12" :width "15" :height "11"}
       [:path {:d "M119.571 12.9047L106 12V23L116.415 22.0532C116.776 22.0203 117.091 21.7947 117.238 21.4634L120.418 14.3087C120.701 13.6734 120.265 12.951 119.571 12.9047Z" :fill "oklch(61% 0.148288 249)"}]]
      [:g {:mask "url(#mask0_7742_77134)"}
       [:ellipse {:cx "117.528" :cy "17.2732" :rx "8.68959" :ry "4.68566" :transform "rotate(-14.2758 117.528 17.2732)" :fill "url(#paint0_linear_7742_77134)"}]]
      [:path {:d "M69 2H21V34H69C74.1716 34 78.6377 30.9804 80.7316 26.6084C80.9059 26.2444 81.2668 26 81.6704 26H105C107.209 26 109 24.209 109 22V13C109 10.791 107.209 9 105 9H81.1416C80.7689 9 80.4298 8.79094 80.2423 8.46883C77.9903 4.60041 73.7991 2 69 2Z" :fill "white"}]
      [:path {:d "M69 2H21V34H69C74.1716 34 78.6377 30.9804 80.7316 26.6084C80.9059 26.2444 81.2668 26 81.6704 26H105C107.209 26 109 24.209 109 22V13C109 10.791 107.209 9 105 9H81.1416C80.7689 9 80.4298 8.79094 80.2423 8.46883C77.9903 4.60041 73.7991 2 69 2Z" :fill "url(#paint1_linear_7742_77134)" :fill-opacity "0.2"}]
      [:rect {:x "60" :y "2" :width "8" :height "32" :fill (red.color/tint color 0.6)}]]
     [:defs
      [:filter#filter0_d_7742_77134 {:x "0" :y "0" :width "121" :height "51" :filterUnits "userSpaceOnUse" :color-interpolation-filters "sRGB"}
       [:feFlood {:flood-opacity "0" :result "BackgroundImageFix"}]
       [:feColorMatrix {:in "SourceAlpha" :type "matrix" :values "0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 127 0" :result "hardAlpha"}]
       [:feOffset {:dx "-14" :dy "5"}]
       [:feGaussianBlur {:stdDeviation "3.5"}]
       [:feComposite {:in2 "hardAlpha" :operator "out"}]
       [:feColorMatrix {:type "matrix" :values "0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0.3 0"}]
       [:feBlend {:mode "normal" :in2 "BackgroundImageFix" :result "effect1_dropShadow_7742_77134"}]
       [:feBlend {:mode "normal" :in "SourceGraphic" :in2 "effect1_dropShadow_7742_77134" :result "shape"}]]
      [:linearGradient#paint0_linear_7742_77134 {:x1 "114.6" :y1 "12.6218" :x2 "116.724" :y2 "22.4717" :gradientUnits "userSpaceOnUse"}
       [:stop {:stop-opacity "0.08"}]
       [:stop {:offset "1" :stop-opacity "0.03"}]]
      [:linearGradient#paint1_linear_7742_77134 {:x1 "50" :y1 "2" :x2 "50" :y2 "34" :gradientUnits "userSpaceOnUse"}
       [:stop {:stop-opacity "0.2"}]
       [:stop {:offset "0.161458" :stop-color "white"}]
       [:stop {:offset "0.453125" :stop-color "white"}]
       [:stop {:offset "0.739583" :stop-opacity "0.2"}]]]]))

(defn eraser
  "Original: IWg."
  [attrs]
  [:svg (merge {:width "113" :height "38" :viewBox "0 0 113 31" :fill :none :class "us-52954d9a"} attrs)
   [:g {:filter "url(#filter0_d_7742_77141)"}
    [:path {:d "M49 1H109C111.209 1 113 2.79086 113 5V26C113 28.2091 111.209 30 109 30H49V1Z" :fill "#F1B2BD"}]
    [:mask#mask0_7742_77141 {:class (cx "us-abe310fa") :maskUnits "userSpaceOnUse" :x "49" :y "1" :width "64" :height "29"}
     [:path {:d "M49 1H109C111.209 1 113 2.79086 113 5V26C113 28.2091 111.209 30 109 30H49V1Z" :fill "#F1B2BD"}]]
    [:g {:mask "url(#mask0_7742_77141)"}
     [:path {:d "M114.474 27.4483L114.5 27.5L115 30.5L47.5 31V25H110.5C113.252 25 113.975 26.4491 114.474 27.4483Z" :fill "black" :fill-opacity "0.12"}]]
    [:path {:opacity "0.5" :d "M98 1H108V25L107 30H97L98 25V1Z" :fill "url(#paint0_linear_7742_77141)"}]
    [:path {:d "M102 0H13V31H100.667C101.07 31 101.434 30.7573 101.59 30.3846L102.846 27.3692C102.948 27.1255 103 26.8641 103 26.6V1C103 0.447715 102.552 0 102 0Z" :fill "oklch(62% 0.028346 248)"}]
    [:path {:d "M102 0H13V31H100.667C101.07 31 101.434 30.7573 101.59 30.3846L102.846 27.3692C102.948 27.1255 103 26.8641 103 26.6V1C103 0.447715 102.552 0 102 0Z" :fill "url(#paint1_linear_7742_77141)" :fill-opacity "0.08"}]
    [:mask#mask1_7742_77141 {:class (cx "us-abe310fa") :maskUnits "userSpaceOnUse" :x "13" :y "0" :width "90" :height "31"}
     [:path {:opacity "0.3" :d "M102 0H13V31H101.219C101.678 31 102.078 30.6877 102.189 30.2425L102.94 27.2389C102.98 27.0802 103 26.9173 103 26.7538V1C103 0.447715 102.552 0 102 0Z" :fill "#C4C4C4"}]]
    [:g {:mask "url(#mask1_7742_77141)"}
     [:path {:opacity "0.4" :d "M13 27H103.5V32H13V27Z" :fill "black"}]]]
   [:defs
    [:filter#filter0_d_7742_77141 {:x "0" :y "0" :width "113" :height "44" :filterUnits "userSpaceOnUse" :color-interpolation-filters "sRGB"}
     [:feFlood {:flood-opacity "0" :result "BackgroundImageFix"}]
     [:feColorMatrix {:in "SourceAlpha" :type "matrix" :values "0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 127 0" :result "hardAlpha"}]
     [:feOffset {:dx "-10" :dy "4"}]
     [:feGaussianBlur {:stdDeviation "1.5"}]
     [:feComposite {:in2 "hardAlpha" :operator "out"}]
     [:feColorMatrix {:type "matrix" :values "0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0.25 0"}]
     [:feBlend {:mode "normal" :in2 "BackgroundImageFix" :result "effect1_dropShadow_7742_77141"}]
     [:feBlend {:mode "normal" :in "SourceGraphic" :in2 "effect1_dropShadow_7742_77141" :result "shape"}]]
    [:linearGradient#paint0_linear_7742_77141 {:x1 "100" :y1 "14.5" :x2 "105" :y2 "14.5" :gradientUnits "userSpaceOnUse"}
     [:stop]
     [:stop {:offset "1" :stop-opacity "0"}]]
    [:linearGradient#paint1_linear_7742_77141 {:x1 "58" :y1 "0" :x2 "58" :y2 "31" :gradientUnits "userSpaceOnUse"}
     [:stop {:stop-color "white"}]
     [:stop {:offset "0.0885417" :stop-color "white" :stop-opacity "0"}]]]])
