(ns board.clipboard.apps.lucid.widgets
  "What the interface blocks of Lucidchart's mockups are: a button, a text input, a table, tabs, a dialog, a
  phone, a window, ... as a widget {:widget kind ...} with what it shows (its labels, its options, which of
  them is selected) read from the properties of the block. Pure: the objects of the board are made of them by
  board.clipboard.apps.lucid.mockup.
  Original: gLf, hLf, rJf, tJf, wJf and the readers t0, u0, w0, MIf, OIf, PIf, RIf, UIf, WIf, YIf, ZIf, gJf, iJf and LIf
  (main.js:261356-261733, 469767)."
  (:require [board.clipboard.apps.lucid.geometry :as geometry]
            [board.frame.model :as frame]
            [board.clipboard.apps.lucid.read :as read]
            [board.clipboard.apps.lucid.text :as text]
            [clojure.string :as str]))

(def ^:private finite? geometry/finite?)

;; ---------------------------------------------------------------------------
;; Readers

(defn- t0
  "The text of area `k` of `props`, as a title. Original: t0."
  [props k]
  (text/plain (get props k)))

(defn- count-of
  "The number `k` of `props` says if it is from 0 to 200. Original: u0."
  [props k]
  (let [v (get props k)] (when (and (finite? v) (<= 0 v 200)) v)))

(defn- labels
  "The texts of the areas `prefix`N of `props`, for N from `from`: `n` of them, else those it has (200 at most).
  Original: w0."
  [props prefix from n]
  (mapv (fn [i] (or (t0 props (keyword (str prefix i))) ""))
        (if n
          (range from (+ from n))
          (take 200 (filter #(<= from %) (read/numbered props prefix))))))

(defn- unit
  "`v` kept between 0 and 1, 0 when it is no number. Original: MIf."
  [v]
  (if (finite? v) (max 0 (min 1 v)) 0))

(defn- selected-index [props] (let [v (:Selected props)] (when (finite? v) (dec v))))
(defn- selected-number [props] (let [v (:Selected props)] (when (finite? v) v)))

(defn- options
  "The options of a group of checkboxes (`checkboxes?`) or radio buttons of `props`: {:label :checked?}.
  Original: RIf."
  [props checkboxes?]
  (let [labels (labels props "Option_" 1 (count-of props :Options))
        selected (:Selected props)]
    (vec (map-indexed (fn [i label]
                        {:label label
                         :checked? (boolean (if checkboxes?
                                              (and (map? selected) (some? (get selected (keyword (str (inc i))))))
                                              (= selected (inc i))))})
                      labels))))

(defn- data-of
  "The text of the Data property of `props`. Original: LIf."
  [props]
  (let [d (:Data props)]
    (when (string? d)
      (when (> (count d) 100000) (read/reject! :too-large))
      d)))

(defn- menu-items
  "The items of a context menu: {:label :checked? :chosen? :disabled? :shortcut}, or separators. Original: UIf."
  [props]
  (if-let [data (data-of props)]
    (into [] (comp (map (fn [line]
                          (let [line (str/trim line)]
                            (if (contains? #{"=" "--"} line)
                              {:separator? true}
                              (let [[d c] (str/split line #"," 2)
                                    g (str/trim (or d ""))
                                    disabled? (boolean (re-matches #"-.+-" g))
                                    [_ marker k] (re-matches #"(?s)^(?:([xo]) )?(.*)$" g)
                                    item (cond-> {:label (if disabled? (subs g 1 (dec (count g))) k)}
                                           (= "x" marker) (assoc :checked? true)
                                           (= "o" marker) (assoc :chosen? true)
                                           disabled? (assoc :disabled? true))]
                                (if (str/blank? c) item (assoc item :shortcut (str/trim c))))))))
                    (take 200))
          (str/split-lines data))
    (mapv (fn [label] {:label label}) (labels props "Item_" 1 nil))))

(defn- tree-items
  "The items of a tree: {:label :depth :open? :folder? :checked?}. Original: WIf."
  [props]
  (if-let [data (data-of props)]
    (into [] (comp (keep (fn [line]
                           (let [[_ indent marker label] (re-matches #"(?s)^([_. ]*)(?:(f|F|\[\+\]|\[-\]|\[x\]|\[\]|>|v|-)(?:\s+|$))?(.*)$" line)]
                             (when (or (seq label) marker)
                               (let [item {:label (or label "") :depth (min 16 (count indent))
                                           :open? (contains? #{"[-]" "v" "F"} marker)
                                           :folder? (contains? #{"f" "[-]" "v" "[+]" "F" ">"} marker)}]
                                 (if (contains? #{"[]" "[x]"} marker) (assoc item :checked? (= "[x]" marker)) item))))))
                   (take 200))
          (str/split-lines data))
    (mapv (fn [label] {:label label :depth 0}) (labels props "Item_" 1 nil))))

(def ^:private checks {"[x]" "☑" "[X]" "☑" "[]" "☐" "[ ]" "☐" "(o)" "◉" "(O)" "◉" "()" "○" "( )" "○"})

(defn- cell-text
  "`s` with the checkboxes and radio buttons in it drawn as such. Original: YIf."
  [s]
  (str/replace s #"(^|\s)(\[[xX ]?\]|\([oO ]?\))(?=\s|$)" (fn [[_ before box]] (str before (get checks box box)))))

(defn- table-rows
  "The cells of a table: its rows of the text of its cells, nil when it has none or too many. Original: ZIf."
  [props]
  (let [cells (keep #(when-let [[_ r c] (re-matches #"Cell_(\d+)_(\d+)" (name %))] [(js/parseInt r 10) (js/parseInt c 10)]) (keys props))
        rows (inc (reduce max -1 (map first cells)))
        columns (inc (reduce max -1 (map second cells)))]
    (when (and (pos? rows) (pos? columns) (<= (* rows columns) 2000))
      (mapv (fn [r] (mapv (fn [c] (cell-text (or (t0 props (keyword (str "Cell_" r "_" c))) ""))) (range columns))) (range rows)))))

(defn- calendar-rows
  "The rows of the days of a calendar. Original: gJf."
  [props]
  (let [days (mapv (fn [k] (let [t (get-in props [k :t])]
                             (when (string? t)
                               (when (> (count t) 100000) (read/reject! :too-large))
                               (str/split t #"\n" -1))))
                   [:Sundays :Monday :Tuedays :Wednesdays :Thursdays :Fridays :Saturdays])]
    (when (= 7 (count (remove nil? days)))
      (let [n (reduce max (map count days))]
        (vec (remove (fn [row] (every? str/blank? row))
                     (map (fn [i] (mapv (fn [d] (str/trim (get d i ""))) days)) (range n))))))))

(defn- picker-columns
  "The columns of a date or time picker: {:x :rows}. Original: iJf."
  [props]
  (let [width (get-in props [:BoundingBox :w])]
    (mapv (fn [i]
            (let [d (get props (keyword (str "Col" i)))]
              {:x (if (and (finite? d) (finite? width) (pos? width)) (unit (/ d width)) 0)
               :rows (mapv (fn [r] (or (t0 props (keyword (str "Option" i r))) "")) (range 1 6))}))
          (range 1 (inc (min 8 (or (count-of props :Columns) 0)))))))

(defn- accessory
  "What an iOS table cell shows at its end. Original: wJf."
  [props]
  (case (:AccessoryIndicatorType props)
    "None" nil
    ("Checkmark" "Check") :check
    ("Detail" "DetailDisclosure" "Info") :info
    :disclosure))

;; ---------------------------------------------------------------------------
;; Devices

(def ^:private android-screens
  "Where the screen is in an Android phone or tablet, as fractions of it. Original: mJf."
  {"Phone" {:x 0.0838 :y 0.129 :w 0.8417 :h 0.761}
   "Large Phone" {:x 0.0838 :y 0.129 :w 0.8417 :h 0.761}
   "Mini Tablet" {:x 0.0887 :y 0.059 :w 0.823 :h 0.882}
   "Tablet" {:x 0.0892 :y 0.059 :w 0.8232 :h 0.882}})

(def ^:private ios-devices
  "[family frame width frame height screen width screen height] of each iOS device block. Original: sJf."
  {"iOSDeviceiPhoneSE" [:iphone 380 800 320 568]
   "iOSDeviceiPhone6s" [:iphone 437 881 375 667]
   "iOSDeviceiPhone6sPlus" [:iphone 478 960 414 736]
   "iOSDeviceiPadPortrait" [:ipad 870 1310 768 1024]
   "iOSDeviceiPadLandscape" [:ipad 1310 870 1024 768]
   "iOSDeviceiPadProPortrait" [:ipad 1150 1595 1024 1366]
   "iOSDeviceiPadProLandscape" [:ipad 1595 1150 1366 1024]})

(defn- android-device
  "The device an Android device block is. Original: rJf."
  [props]
  (let [name (str (:AndroidDeviceName props))
        tablet? (or (str/includes? name "Tablet") (and (= "Custom" name) (= "Tablet" (:CustomDeviceType props))))
        landscape? (= "landscape" (:Orientation props))
        {:keys [x y w h] :as screen} (get android-screens name (get android-screens (if tablet? "Tablet" "Phone")))]
    {:widget :device :family (if tablet? :android-tablet :android) :landscape? landscape?
     :screen (if landscape? {:x y :y (- 1 x w) :w h :h w} screen)}))

(defn- ios-device
  "The device an iOS device block is, nil for another. Original: tJf."
  [class]
  (when-let [[family w h sw sh] (get ios-devices class)]
    {:widget :device :family family :landscape? (> w h)
     :screen {:x (/ (/ (- w sw) 2) w) :y (/ (/ (- h sh) 2) h) :w (/ sw w) :h (/ sh h)}}))

;; ---------------------------------------------------------------------------
;; The widgets

(def ^:private icon-names
  #{"Dislike" "New" "Like" "Copy" "Paste" "Email" "Cancel" "Trash" "Cut" "Collapse" "Check" "Back" "Delete" "Refresh"
    "Expand" "Warning" "Information" "Forward" "Settings" "Download" "Sharing" "Undo" "Help" "Previous" "Error" "Image"
    "Next" "Search"})

(defn widget
  "The widget the block of `class` with `props` is, nil when it is none. Original: gLf."
  [class props]
  (let [android-icon (second (re-matches #"AndroidIcon(.+)" (str class)))
        t #(t0 props %)
        pair #(labels props %1 %2 %3)]
    (cond
      (contains? icon-names android-icon) {:widget :icon :name (str/lower-case android-icon)}
      (contains? ios-devices class) (ios-device class)
      :else
      (case class
        "AndroidDevice" (android-device props)
        "UI2BrowserBlock" {:widget :window :kind :browser :title (t :Title) :url (t :URL)}
        "UI2WindowBlock" {:widget :window :kind :window :title (t :Title)}
        "UI2DialogBlock" {:widget :window :kind :dialog :title (t :Title) :text (t :Text)}
        "UI2AreaBlock" {:widget :area}
        "UI2ElementBlock" {:widget :area :text (t :Text)}
        "UI2ButtonBlock" {:widget :button :label (t :Text)}
        "AndroidButton" {:widget :button :label (t :Label)}
        "UI2ButtonBarBlock" {:widget :button-group :axis :horizontal :selected (selected-index props) :labels (pair "Button_" 1 (count-of props :Buttons))}
        "UI2VerticalButtonBarBlock" {:widget :button-group :axis :vertical :selected (selected-index props) :labels (pair "Button_" 1 (count-of props :Buttons))}
        "UI2TextInputBlock" {:widget :input :text (t :Text)}
        "AndroidTextBox" {:widget :input :text (t :Label)}
        "UI2SearchBlock" {:widget :input :text (t :Search) :icon :search}
        "UI2DatePickerBlock" {:widget :input :text (t :Date) :icon :calendar}
        "UI2NumericStepperBlock" {:widget :input :text (t :Number) :icon :stepper}
        "UI2SelectBlock" {:widget :select :text (t :Selected)}
        "UI2CheckBoxBlock" {:widget :checkboxes :axis :vertical :options (options props true)}
        "UI2HorizontalCheckBoxBlock" {:widget :checkboxes :axis :horizontal :options (options props true)}
        "UI2RadioBlock" {:widget :radios :axis :vertical :options (options props false)}
        "UI2HorizontalRadioBlock" {:widget :radios :axis :horizontal :options (options props false)}
        "AndroidCheckBox" {:widget :checkboxes :axis :vertical :options [{:label "" :checked? (true? (:Checked props))}]}
        "AndroidRadioButton" {:widget :radios :axis :vertical :options [{:label "" :checked? (true? (:Checked props))}]}
        "AndroidToggle" {:widget :toggle :on? (true? (:Checked props)) :label (t (if (true? (:Checked props)) :LabelOn :LabelOff))}
        "UI2HSliderBlock" {:widget :slider :axis :horizontal :value (unit (:ScrollVal props))}
        "UI2VSliderBlock" {:widget :slider :axis :vertical :value (unit (:ScrollVal props))}
        "AndroidSlider" {:widget :slider :axis :horizontal :value (unit (:BarPosition props))}
        "UI2ProgressBarBlock" {:widget :progress :value (unit (:ScrollVal props))}
        "AndroidProgressBar" {:widget :progress :value (unit (:BarPosition props))}
        "UI2HScrollBlock" {:widget :scrollbar :axis :horizontal :value (unit (:ScrollVal props))}
        "UI2VScrollBlock" {:widget :scrollbar :axis :vertical :value (unit (:ScrollVal props))}
        ("UI2TabBarContainerBlock" "UI2TabBar2ContainerBlock")
        {:widget :tabs :axis :horizontal :panel? true :selected (selected-index props) :labels (pair "Tab_" 1 (count-of props :Tabs))}
        "UI2VTabBarContainerBlock" {:widget :tabs :axis :vertical :panel? true :selected (selected-index props) :labels (pair "Tab_" 1 (count-of props :Tabs))}
        "AndroidTabs" {:widget :tabs :axis :horizontal :selected (selected-index props) :labels (pair "Tab_" 0 (count-of props :Tabs))}
        "UI2LinkBarBlock" {:widget :links :style :bar :labels (pair "Link_" 1 (count-of props :Links))}
        "UI2BreadCrumbsBlock" {:widget :links :style :breadcrumbs :labels (pair "Link_" 1 (count-of props :Links))}
        "UI2MenuBarBlock" {:widget :links :style :menu :selected (selected-index props) :labels (pair "MenuItem_" 1 (count-of props :Buttons))}
        "UI2PaginationBlock" {:widget :links :style :pagination
                              :labels (conj (into [(or (t :Text_prev) "")] (pair "Link_" 1 (count-of props :Links))) (or (t :Text_next) ""))}
        "UI2AtoZBlock" {:widget :links :style :index :labels (pair "Text_" 0 nil)}
        "UI2ContextMenuBlock" {:widget :menu :items (menu-items props)}
        "AndroidListItems" {:widget :list :header (when-not (false? (:ShowHeader props)) (t :Header)) :items (pair "Item_" 0 (count-of props :Items))}
        "UI2TreePaneBlock" {:widget :tree :items (tree-items props)}
        "UI2AccordionBlock" {:widget :accordion :selected (selected-index props)
                             :panels (mapv (fn [label content] {:label label :content content})
                                           (pair "Panel_" 1 (count-of props :Panels)) (pair "Content_" 1 (count-of props :Panels)))}
        "UI2TableBlock" {:widget :table :rows (table-rows props)}
        "UI2CalendarBlock" {:widget :calendar :title (t :Month) :rows (calendar-rows props)}
        "UI2AlertBlock" {:widget :dialog :title (t :Title) :text (t :Txt) :buttons (pair "Button_" 1 (count-of props :Buttons))}
        "AndroidAlertDialog" {:widget :dialog :title (t :DialogTitle) :text (t :DialogText) :buttons (pair "Button_" 0 (count-of props :Buttons))}
        ("AndroidDateDialog" "AndroidTimeDialog")
        {:widget :dialog :title (t :DialogTitle)
         :text (let [[a b c] (map #(get (pair "Label_" 0 nil) % "") [3 4 5])]
                 (not-empty (str/trim (if (= "AndroidTimeDialog" class) (str a ":" b " " c) (str/join " " (remove str/blank? [a b c]))))))
         :buttons (pair "Button_" 0 (count-of props :Buttons))}
        "UI2TooltipSquareBlock" {:widget :tooltip :text (t :Tip)}
        "UI2CalloutBlock" {:widget :callout :text (t :Txt)}
        "UI2HelpIconBlock" {:widget :icon :name "help"}
        ("UI2ImageBlock" "AndroidImageBlock") {:widget :media :kind :image :label (t :Text)}
        "UI2VideoBlock" {:widget :media :kind :video :label (t :Text)}
        "UI2AudioBlock" {:widget :media :kind :audio :label (t :Text)}
        "UI2MapBlock" {:widget :media :kind :map :label (t :Text)}
        "UI2WebcamBlock" {:widget :media :kind :webcam}
        "UI2BarChartBlock" {:widget :media :kind :bar-chart :label (t :Label)}
        "UI2ColumnChartBlock" {:widget :media :kind :column-chart :label (t :Label)}
        "UI2LineChartBlock" {:widget :media :kind :line-chart :label (t :Label)}
        "UI2PieChartBlock" {:widget :media :kind :pie-chart :label (t :Label)}
        "AndroidTextBlock" {:widget :text :text (t :Label) :border? (not (false? (:ShowBorder props)))}
        "AndroidActionBar" {:widget :bar :kind :action}
        "AndroidBrowserBar" {:widget :bar :kind :browser}
        "UI2HorizontalSplitterBlock" {:widget :divider :axis :horizontal}
        "UI2VerticalSplitterBlock" {:widget :divider :axis :vertical}
        "UI2PlaybackControlsBlock" {:widget :media-controls}
        "UI2ColorPickerBlock" {:widget :swatch}
        "UI2CaptchaBlock" {:widget :captcha :text (apply str (map t [:C0_Text :A1_Text :P2_Text :T3_Text :C4_Text :H5_Text :A6_Text]))}
        ("Image_ui_formatting_toolbar" "Image_ui_formatting_toolbar2") {:widget :toolbar}
        "iOSBasicCell" {:widget :cell :title (t :text) :accessory (accessory props)}
        "iOSSubtitleCell" {:widget :cell :title (t :subtext) :subtitle (t :text) :accessory (accessory props)}
        "iOSRightDetailCell" {:widget :cell :title (t :subtext) :detail (t :text) :detail-side :right :accessory (accessory props)}
        "iOSLeftDetailCell" {:widget :cell :title (t :subtext) :detail (t :text) :detail-side :left :accessory (accessory props)}
        "iOSTableGroupedSectionBreak" {:widget :section-break :footer (t :text) :header (t :bottom-text)}
        "iOSTablePlainHeaderFooter" {:widget :section-header :text (t :text)}
        "iOSButton" {:widget :text-button :label (t :Text)}
        "iOSSegmentedControl" {:widget :button-group :axis :horizontal :selected (selected-number props) :labels (pair "Tab_" 0 (count-of props :Tabs))}
        "iOSStepper" {:widget :stepper}
        "iOSToggle" {:widget :toggle :on? (true? (:ToggleOn props))}
        "iOSProgressBar" {:widget :progress :value (unit (:BarPosition props))}
        "iOSSlider" {:widget :slider :axis :horizontal :value (unit (:BarPosition props))}
        "iOSPageControls" {:widget :page-dots :count (or (count-of props :Pages) 0) :selected (selected-number props)}
        "iOSSearchBar" {:widget :input :text (t :Search) :icon :search}
        ("iOSDatePicker" "iOSTimePicker" "iOSCountdownPicker") {:widget :picker :columns (picker-columns props)}
        "iOSUniversalKeyboard" {:widget :media :kind :keyboard}
        "iOSStatusBar" {:widget :status-bar :time (t :Text) :carrier (t :Carrier)}
        "iOSNavBar" {:widget :nav-bar :title (t :Title) :left (when-not (false? (:ShowLeftText props)) (t :LeftText))
                     :right (when-not (false? (:ShowRightText props)) (t :RightText)) :back? (not (false? (:ShowArrow props)))}
        "iOSTabs" {:widget :tab-bar :selected (selected-number props) :labels (pair "Tab_" 0 (count-of props :Tabs))}
        nil))))

;; ---------------------------------------------------------------------------
;; The scale of a mockup's devices

(defn- device-of
  "The device the block `n` is, nil for another kind of block."
  [{:keys [class props]}]
  (cond (= "AndroidDevice" class) (android-device props)
        (contains? ios-devices class) (ios-device class)))

(defn- fitting-scale
  "The scale that makes the frame of `device` (a phone, a tablet) fit the screen of a block of the size `box`
  {:w :h}, nil when it is not near the usual (0.8). Original: YNf."
  [{:keys [family landscape? screen]} {:keys [w h]}]
  (when-let [frame-type (get {:iphone :iphone-8 :ipad :ipad :android :android} family)]
    (let [px (if landscape? (* (:h screen) h) (* (:w screen) w))]
      (when (and (finite? px) (pos? px))
        (let [{:keys [left right]} (get frame/screen-insets frame-type)
              scale (/ (- (:width (get frame/frame-sizes frame-type)) left right) px)]
          (when (<= 0.5 (/ scale 0.8) 2) scale))))))

(defn device-scale
  "The scale (of the board's units to Lucid's) the devices among `nodes` say: the one most of them agree on (within a
  hundredth), else 0.8. Original: KSf with ZNf."
  [nodes]
  (let [scales (keep (fn [n]
                       (when-let [device (device-of n)]
                         (when (zero? (mod (* 90 (js/Math.round (/ (or (:angle n) 0) 90))) 360))
                           (fitting-scale device (get-in n [:props :BoundingBox])))))
                     nodes)]
    (or (when (seq scales)
          (apply max-key (fn [c] (count (filter #(< (js/Math.abs (dec (/ c %))) 0.01) scales))) (reverse scales)))
        0.8)))
