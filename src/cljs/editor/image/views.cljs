(ns editor.image.views
  "A doc's picture and file blocks. A picture shows at its natural size, no wider
  than the text, by its thumbnail while it uploads; selecting it (a click)
  gives it a bar (caption, how it sits in the text, crop, download, replace),
  handles to resize it, and a caption under it; a click on a selected one
  opens it in the lightbox. A file is its name and what is known of it.
  Original: editor.image.views and the attachment block of a doc."
  (:require ["react-dom" :as react-dom]
            [app.api :as api]
            [board.attachment.model :as attachment-model]
            [board.attachment.upload :as upload]
            [clojure.string :as str]
            [common.icon :refer [icon]]
            [editor.core.state.clipboard]
            [editor.core.views.field :as field]
            [editor.image.state :as state]
            [reagent.core :as r]
            [red.keyboard.views :as kb]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private blue "rgb(35,134,222)")
(def ^:private page-vk {:page? true})

(declare download!)

(def ^:private trap
  "Where the caret is on a picture or file block (it is selected as a whole): a spot of text
  before and after it, as the original's block has."
  [:span {:content-editable true :suppress-content-editable-warning true
          :class "selection-trap us-02a20706 us-3d0e5c37 us-3d8ee0f3 us-a7b331c0 us-e2682575 us-29a0b051 us-968353c9 us-4286499f"}
   "\uFEFF"])

(defn- file-icon
  "The tile of a file's type: its color, and its extension between two lines. Original: the
  attachment block's file icon (the card's QUe in HTML)."
  [attachment]
  [:div {:class "us-18c54492 us-56a6cb64 us-095ad1d2 us-53606eab us-92cab5c4"
         :style {:background-color (attachment-model/mime-info (:mime-type attachment) :color)
                 :color "var(--us-fg-on-color-31249f46)" :width "40px" :height "40px"}}
   [:svg {:width 20 :height 20 :view-box "0 0 20 20" :fill "none" :preserve-aspect-ratio "xMidYMid slice"
          :class "us-697757cf us-c54375ed us-f24a24a4 us-90a05528" :style {:flex-basis "20px"}}
    [:g {:class "us-8ec666ab"}
     [:path {:opacity "0.5" :d "M3 4L6 1L16 1C16.5523 1 17 1.44772 17 2V4" :stroke "currentColor" :stroke-width 2 :stroke-linecap "round"}]
     [:path {:opacity "0.5" :d "M3 17V18C3 18.5523 3.44772 19 4 19H16C16.5523 19 17 18.5523 17 18V17" :stroke "currentColor"
             :stroke-width 2 :stroke-linecap "round"}]
     [:text {:y 10 :x 10 :text-anchor "middle" :font-size 10 :font-weight "bold" :fill "currentColor" :dy 1
             :dominant-baseline "central" :font-family "Dinsical, system-ui, sans-serif"}
      (some-> (attachment-model/extension attachment) str/upper-case)]]]])

(defn- file-block
  "A file of a doc: a card of its type's tile, its name and type and size, and a download button.
  Original: the attachment block (its section card)."
  [attrs attachment]
  [:figure (assoc attrs
                  :style {:position :relative :margin "calc(var(--page-lh) * 0.66) auto 0" :padding 0
                          :max-width "var(--ideal-text-width)"})
   trap
   [:section {:class "us-18c54492 us-c7fd745c us-49cc43dd us-3423d080 us-095ad1d2 us-6af6dbd8 us-49dd779b us-aa0a7021 us-17979cfb us-70ba5c6d us-193fa91d us-2f32db7d"
              :content-editable false}
    [file-icon attachment]
    [:div {:class "us-095ad1d2 us-4c8942f4 us-687a0a88 us-969368ba us-53606eab us-14d2eb58 us-e4c41574"}
     [:h1 {:class "us-41c86ec1 us-6431b0d5 us-73b7d22a us-56b39a98 us-68b53c54" :style {:margin-top 0}}
      [:span {:class "us-697757cf us-14d2eb58 us-55dfc0f6"}
       [:span {:class "us-6065b53b us-ac9c5eed us-8fdbf696 us-64bbc3ec us-f24a24a4"} (attachment-model/display-name attachment)]]]
     [:p {:class "us-1b8ccb6f us-41de6933" :style {:margin 0}} (attachment-model/info-text attachment)]]
    [:button {:type "button" :aria-description "Download file" :aria-label "Download file"
              :class "us-99278b9d us-75801d75 us-0874e10e us-65cc9983 us-387392d1 us-089367ae us-f24a24a4 us-d90531eb us-a2710146 us-373e3e65 us-0998193c"
              :style {:width "40px" :height "40px" :display :flex :align-items :center :justify-content :center}
              :on-mouse-down #(.preventDefault %)
              :on-click (fn [^js e] (.stopPropagation e) (download! attachment))}
     [icon {:icon :download-20}]]]
   trap])

;; ---------------------------------------------------------------------------
;; The bar

(defn- bar-button [{:keys [label icon-name active? on-click]}]
  [:button {:type :button :aria-description label :aria-label label :aria-pressed (boolean active?)
            :on-mouse-down #(.preventDefault %)
            :on-click on-click
            :style {:width "32px" :height "32px" :border 0 :border-radius "4px" :cursor :pointer :padding 0
                    :display :flex :align-items :center :justify-content :center :color "white"
                    :background (if active? blue "transparent")}}
   [icon {:icon icon-name :width 20 :height 20}]])

(defn- separator [] [:span {:style {:width "1px" :height "20px" :background "rgba(255,255,255,0.2)" :margin "0 4px"}}])

(defn- bar-shell
  "The dark bar over the element `el`."
  [^js el & children]
  (when-let [rect (some-> el .getBoundingClientRect)]
    (react-dom/createPortal
     (r/as-element
      (into [:div {:data-wc "image-bar" :on-mouse-down #(.stopPropagation %)
                   :style {:position :fixed :left (- (+ (.-left rect) (/ (.-width rect) 2)) 200) :top (- (.-top rect) 48)
                           :z-index 600 :height "40px" :box-sizing :border-box :display :flex :align-items :center :padding "0 4px"
                           :border-radius "8px" :background "oklch(0.3 0.03 248)" :box-shadow "0 4px 16px rgba(0,0,0,.3)"}}]
            children))
     js/document.body)))

(defn- download! [{:keys [attachment-id file-name metadata]}]
  (let [save! (fn [url]
                (let [a (js/document.createElement "a")]
                  (set! (.-href a) url)
                  (set! (.-download a) (or file-name "image"))
                  (.click a)))]
    (if (api/server-mode?)
      (-> (upload/download-url attachment-id) (.then save!) (.catch (fn [_] nil)))
      (when-let [url (:thumbnail-url metadata)] (save! url)))))

(defn- replace! [editor-id block-id]
  (let [^js input (js/document.createElement "input")]
    (set! (.-type input) "file")
    (set! (.-accept input) "image/*")
    (.addEventListener input "change"
                       (fn [_]
                         (when (pos? (.. input -files -length))
                           (flow/dispatch-sync :editor.core.state.clipboard/paste-attachments page-vk editor-id
                                               [block-id 0] [block-id 0] (vec (array-seq (.-files input))))
                           (flow/dispatch-sync :editor.core.state.clipboard/remove-attachment-block page-vk editor-id block-id))))
    (.click input)))

(defn- bar [^js el editor-id block-id {:keys [fit caption-visible? attachment]}]
  (let [apply-attrs #(flow/dispatch-sync ::state/set-attrs editor-id block-id %)]
    [bar-shell el
     [bar-button {:label (if caption-visible? "Hide caption" "Add caption") :icon-name :image-caption-20 :active? caption-visible?
                  :on-click #(apply-attrs {:caption-visible? (when-not caption-visible? true)})}]
     [separator]
     [bar-button {:label "Align left" :icon-name :image-align-left-20 :active? (= "text-left" fit)
                  :on-click #(apply-attrs {:fit "text-left"})}]
     [bar-button {:label "Center" :icon-name :image-align-center-20 :active? (nil? fit)
                  :on-click #(apply-attrs {:fit nil})}]
     [bar-button {:label "Fit to text" :icon-name :image-fit-to-text-20 :active? (= "text" fit)
                  :on-click #(apply-attrs {:fit "text" :width nil})}]
     [separator]
     [bar-button {:label "Crop image" :icon-name :crop-constrained-20
                  :on-click #(flow/dispatch ::state/start-crop editor-id block-id)}]
     [bar-button {:label "Download file" :icon-name :download-20 :on-click #(download! attachment)}]
     [bar-button {:label "Replace image" :icon-name :image-replace-20 :on-click #(replace! editor-id block-id)}]
     [separator]
     [bar-button {:label "Deselect" :icon-name :close-20 :on-click #(flow/dispatch ::state/deselect)}]]))

;; ---------------------------------------------------------------------------
;; The picture

(defn- handle [style on-down]
  [:div {:role "separator" :on-mouse-down on-down
         :style (merge {:position :absolute :width "10px" :height "10px" :box-sizing :border-box :background "white"
                        :border "1px solid rgba(0,0,0,0.2)" :border-radius "2px" :z-index 2}
                       style)}])

(defn- natural [attachment]
  (let [{:keys [width height]} (attachment-model/natural-size attachment)]
    {:width (or width 300) :height (or height 200)}))

(defn- crop-editor
  "The picture with its crop rect: drag the rect or a handle; Done applies it,
  Cancel (or Escape) goes back. `shown-w` is the width the whole picture is
  shown at."
  [^js el editor-id block-id block]
  (let [{:keys [attachment]} block
        nat (natural attachment)
        shown-w (min (:width nat) (or (some-> el .-parentElement .-offsetWidth) (:width nat)))
        scale (/ shown-w (:width nat))
        c (state/crop-of block nat)
        rect (r/atom {:x (* scale (:x c)) :y (* scale (:y c)) :w (* scale (:width c)) :h (* scale (:height c))})
        square? (r/atom false)
        full {:x 0 :y 0 :w shown-w :h (* scale (:height nat))}
        clamp (fn [{:keys [x y w h]}]
                (let [w (max 16 (min w (- (:w full) 0))) h (max 16 (min h (:h full)))
                      x (max 0 (min x (- (:w full) w))) y (max 0 (min y (- (:h full) h)))]
                  {:x x :y y :w w :h h}))
        drag! (fn [mode ^js e]
                (.preventDefault e) (.stopPropagation e)
                (let [x0 (.-clientX e) y0 (.-clientY e) start @rect
                      move (fn [^js ev]
                             (let [dx (- (.-clientX ev) x0) dy (- (.-clientY ev) y0)
                                   {:keys [x y w h]} start
                                   [x y w h] (case mode
                                               :move [(+ x dx) (+ y dy) w h]
                                               :n [x (+ y dy) w (- h dy)] :s [x y w (+ h dy)]
                                               :w [(+ x dx) y (- w dx) h] :e [x y (+ w dx) h]
                                               :nw [(+ x dx) (+ y dy) (- w dx) (- h dy)] :ne [x (+ y dy) (+ w dx) (- h dy)]
                                               :sw [(+ x dx) y (- w dx) (+ h dy)] :se [x y (+ w dx) (+ h dy)])
                                   [w h] (if @square? (let [m (min w h)] [m m]) [w h])
                                   ;; A resize from the left or top keeps the far edge.
                                   x (if (and (#{:w :nw :sw} mode) @square?) (- (+ (:x start) (:w start)) w) x)
                                   y (if (and (#{:n :nw :ne} mode) @square?) (- (+ (:y start) (:h start)) h) y)]
                               (reset! rect (clamp {:x x :y y :w w :h h}))))
                      up (fn up [_]
                           (.removeEventListener js/window "mousemove" move)
                           (.removeEventListener js/window "mouseup" up))]
                  (.addEventListener js/window "mousemove" move)
                  (.addEventListener js/window "mouseup" up)))
        done! (fn []
                (let [{:keys [x y w h]} @rect
                      whole? (and (<= x 0.5) (<= y 0.5) (>= w (- (:w full) 1)) (>= h (- (:h full) 1)))]
                  (flow/dispatch-sync ::state/set-attrs editor-id block-id
                                      (if whole?
                                        {:crop-rect nil :width nil}
                                        {:crop-rect {:x (/ x scale) :y (/ y scale) :width (/ w scale) :height (/ h scale)}
                                         :width (js/Math.round w)}))
                  (flow/dispatch ::state/end-crop)))
        src (get-in attachment [:metadata :thumbnail-url])]
    (fn [^js el _editor-id _block-id _block]
      (let [{:keys [x y w h]} @rect]
        [:div {:data-wc "image-crop" :style {:position :relative :width (str shown-w "px") :max-width "100%"
                                              :aspect-ratio (str (:width nat) " / " (:height nat)) :user-select :none}}
         [kb/bindings {"enter" (fn [] (done!) true) "esc" (fn [] (flow/dispatch ::state/end-crop) true)} :modal? true]
         [:img {:src src :alt "" :draggable false :style {:position :absolute :inset 0 :width "100%" :height "100%" :opacity 0.35}}]
         [:div {:on-mouse-down #(drag! :move %)
                :style {:position :absolute :left x :top y :width w :height h :overflow :hidden :cursor :move
                        :outline "1px solid rgba(255,255,255,0.9)" :box-shadow "0 0 0 1px rgba(0,0,0,0.3)"}}
          [:img {:src src :alt "" :draggable false
                 :style {:position :absolute :left (- x) :top (- y) :width (str shown-w "px") :height (str (:h full) "px") :max-width :none}}]]
         (for [[mode [hx hy cursor]] {:nw [x y "nwse-resize"] :n [(+ x (/ w 2)) y "ns-resize"] :ne [(+ x w) y "nesw-resize"]
                                      :e [(+ x w) (+ y (/ h 2)) "ew-resize"] :se [(+ x w) (+ y h) "nwse-resize"]
                                      :s [(+ x (/ w 2)) (+ y h) "ns-resize"] :sw [x (+ y h) "nesw-resize"] :w [x (+ y (/ h 2)) "ew-resize"]}]
           ^{:key mode} [handle {:left (- hx 5) :top (- hy 5) :cursor cursor} #(drag! mode %)])
         [bar-shell el
          [bar-button {:label "Reset crop" :icon-name :crop-reset-20 :on-click #(reset! rect full)}]
          [separator]
          [bar-button {:label "Freeform" :icon-name :crop-freeform-20 :active? (not @square?) :on-click #(reset! square? false)}]
          [bar-button {:label "Square" :icon-name :obj-square-outline-20 :active? @square?
                       :on-click #(do (reset! square? true) (swap! rect (fn [{:keys [w h] :as r}] (let [m (min w h)] (assoc r :w m :h m)))))}]
          [separator]
          [bar-button {:label "Done" :icon-name :check-2-20 :on-click done!}]
          [bar-button {:label "Cancel" :icon-name :close-20 :on-click #(flow/dispatch ::state/end-crop)}]]]))))

(defn- picture [attrs editor-id block-id block]
  (r/with-let [drag (r/atom nil)
               frame (r/atom nil)
               outside! (fn [^js e]
                          (let [sel (flow/sub @flow/app-db ::state/selected)]
                            (when (and (= block-id (:block-id sel))
                                       (not (.closest (.-target e) (str "[data-block-id=\"" block-id "\"],[data-wc=image-bar]"))))
                              (flow/dispatch ::state/deselect))))
               _ (.addEventListener js/document "mousedown" outside!)]
    (let [{:keys [attachment fit width content caption-visible?]} block
          nat (natural attachment)
          crop (state/crop-of block nat)
          selected? (let [s (<sub ::state/selected)] (and (= block-id (:block-id s)) (= editor-id (:editor-id s))))
          cropping? (let [s (<sub ::state/cropping)] (and (= block-id (:block-id s)) (= editor-id (:editor-id s))))
          src (get-in attachment [:metadata :thumbnail-url])
          w (or @drag width (:width crop))
          text-fit? (and (= "text" fit) (nil? @drag))
          start-resize (fn [dir factor ^js e]
                         (.preventDefault e) (.stopPropagation e)
                         (let [x0 (.-clientX e) y0 (.-clientY e)
                               start-w (some-> @frame .-offsetWidth)
                               max-w (or (some-> @frame .-parentElement .-offsetWidth) start-w)
                               ratio (/ (:width crop) (:height crop))
                               move (fn [^js ev]
                                      (let [nw (if (= dir :down)
                                                 (+ start-w (* ratio (- (.-clientY ev) y0)))
                                                 (+ start-w (* dir factor (- (.-clientX ev) x0))))]
                                        (reset! drag (js/Math.round (max 32 (min max-w nw))))))
                               up (fn up [_]
                                    (.removeEventListener js/window "mousemove" move)
                                    (.removeEventListener js/window "mouseup" up)
                                    (when-let [w @drag]
                                      (reset! drag nil)
                                      (flow/dispatch-sync ::state/set-attrs editor-id block-id
                                                          (cond-> {:width w} (= "text" fit) (assoc :fit nil)))))]
                           (.addEventListener js/window "mousemove" move)
                           (.addEventListener js/window "mouseup" up)))
          centered? (not= "text-left" fit)]
      [:figure (assoc attrs
                      :style {:position :relative :margin "calc(var(--page-lh) * 0.66) auto 0" :padding 0
                              :max-width "var(--ideal-text-width)"})
       trap
       [:div {:content-editable false}
       (when (and selected? (not cropping?)) [kb/bindings {"esc" (fn [] (flow/dispatch ::state/deselect) true)}])
       [:div {:data-wc "image-frame" :ref #(reset! frame %)
              :style {:position :relative :width (if text-fit? "100%" (some-> w (str "px"))) :max-width "100%"
                      :margin (if centered? "0 auto" 0)}}
        (if cropping?
          [crop-editor @frame editor-id block-id block]
          [:div {:on-click (fn [^js e]
                             (.stopPropagation e)
                             (if selected?
                               (flow/dispatch ::state/expand src (get-in attachment [:file-name]))
                               (flow/dispatch ::state/select editor-id block-id)))
                 :style {:position :relative :overflow :hidden :cursor (if selected? "zoom-in" "pointer")
                         :aspect-ratio (str (:width crop) " / " (:height crop))
                         :outline (when selected? (str "2px solid " blue)) :outline-offset "-1px" :border-radius "2px"}}
           [:img {:src src :alt (or (:file-name attachment) "") :draggable false :data-wc "image-block"
                  :style {:position :absolute :max-width :none :height :auto
                          :width (str (* 100 (/ (:width nat) (:width crop))) "%")
                          :left (str (* -100 (/ (:x crop) (:width crop))) "%")
                          :top (str (* -100 (/ (:y crop) (:height crop))) "%")}}]])
        (when (and selected? (not cropping?))
          [:<>
           [handle {:right "-5px" :top "calc(50% - 5px)" :cursor "ew-resize"} #(start-resize 1 (if centered? 2 1) %)]
           (when centered? [handle {:left "-5px" :top "calc(50% - 5px)" :cursor "ew-resize"} #(start-resize -1 2 %)])
           [handle {:left "calc(50% - 5px)" :bottom "-5px" :cursor "ns-resize"} #(start-resize :down 1 %)]
           [bar @frame editor-id block-id block]])]
       (when caption-visible?
         [:input {:type :text :data-wc "image-caption" :placeholder "Add a caption…" :aria-label "Caption"
                  :default-value (apply str (filter string? content))
                  :ref #(field/keep-native-events! % (fn [v] (flow/dispatch-sync ::state/set-caption editor-id block-id v)))
                  :on-mouse-down #(.stopPropagation %)
                  :on-key-down #(.stopPropagation %)
                  :style {:display :block :width (if text-fit? "100%" (some-> w (str "px"))) :max-width "100%" :box-sizing :border-box
                          :margin (if centered? "6px auto 0" "6px 0 0") :padding 0 :border 0 :outline 0 :background :none
                          :font-size "calc(var(--page-fs) * 0.78)" :color "var(--color-image-caption, var(--us-fg-subtler-5522f09d))" :font-family :inherit}}])]
       trap])
    (finally (.removeEventListener js/document "mousedown" outside!))))

(defn block
  "The picture or file block `block` of doc `editor-id` inside the block element
  `attrs`."
  [attrs editor-id block-id {:keys [attachment] :as block}]
  (if (= :image (attachment-model/kind attachment))
    [picture attrs editor-id block-id block]
    [file-block attrs attachment]))

(defn- lightbox-view [{:keys [url name]}]
  (r/with-let [on-key (fn [^js e]
                        (when (= "Escape" (.-key e))
                          (.stopPropagation e)
                          (flow/dispatch ::state/collapse)))
               _ (.addEventListener js/document "keydown" on-key true)]
    [:div {:data-wc "lightbox" :role "dialog" :aria-label (or name "Image") :on-click #(flow/dispatch ::state/collapse)
           :style {:position :fixed :inset 0 :z-index 900 :background "rgba(10,18,26,0.88)" :display :flex :align-items :center
                   :justify-content :center :cursor "zoom-out"}}
     [:img {:src url :alt (or name "") :style {:max-width "92vw" :max-height "92vh" :object-fit :contain}}]]
    (finally (.removeEventListener js/document "keydown" on-key true))))

(defn lightbox
  "The picture shown full size over the page, when one is expanded."
  []
  (when-let [shown (<sub ::state/lightbox)]
    (react-dom/createPortal (r/as-element [lightbox-view shown]) js/document.body)))
