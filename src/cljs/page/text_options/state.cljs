(ns page.text-options.state
  "A doc's text size and layout: the font scale (:l, :m or :s) and the text
  width (:narrow or :wide), kept in the user's settings under :doc, so every
  doc shows them. Original: page.text-options.state (main.js:236873-236905,
  458259-458264: font-scale Xie, set-font-scale Yie, text-width Zie,
  set-text-width $ie, scale-down aje, scale-up bje).
  The doc's theme follows both (pages-light-{l,m,s}[-w], main.js:514817-514833):
  the text is 20px with a 30px line at :l, 18px and 26px at :m, 16px and 22px
  at :s; the text column is 700px wide, 1050px with :wide."
  (:require [account.state.user :as user]
            [uni.flow :as flow]))

(def font-scales
  "The sizes of a doc's text by scale: {:font-size :line-height}. Original:
  the themes' jH and oE ($Hm, lbj, ZHm, main.js:435848)."
  {:l {:font-size 20 :line-height 30}
   :m {:font-size 18 :line-height 26}
   :s {:font-size 16 :line-height 22}})

(def text-widths
  "The width of the text column by text width. Original: the themes' ideal-text-width."
  {:narrow 700 :wide 1050})

(flow/reg-sub ::font-scale
              ;; Original: Xie (font-scale :m unless set).
              (fn [data] (or (get-in data [:doc :font-scale]) :m))
              [::user/user-data []])

(flow/reg-sub ::text-width
              ;; Original: Zie (text-width :narrow unless set).
              (fn [data] (or (get-in data [:doc :text-width]) :narrow))
              [::user/user-data []])

(flow/reg-sub ::metrics
              ;; The font size and line height, and the width of the column.
              (fn [{:keys [scale width]} _]
                (assoc (font-scales scale (font-scales :m)) :ideal-text-width (text-widths width 700)))
              {:scale [::font-scale] :width [::text-width]})

(defn set-font-scale
  "Original: Yie (QF with [:doc :font-scale])."
  [db scale]
  (user/update-user-data db [:doc :font-scale] scale))

(defn set-text-width
  "Original: $ie (QF with [:doc :text-width])."
  [db width]
  (user/update-user-data db [:doc :text-width] width))

(defn scale-down
  "Text a step smaller: large, medium, small; then, at the smallest, the
  narrow column goes wide. Original: aje."
  [db]
  (let [scale (flow/sub db ::font-scale)
        width (flow/sub db ::text-width)]
    (case scale
      :s (if (= :narrow width) (set-text-width db :wide) db)
      :m (set-font-scale db :s)
      (set-font-scale db :m))))

(defn scale-up
  "Text a step larger: small, medium, large; then, at the largest, the wide
  column goes narrow. Original: bje."
  [db]
  (let [scale (flow/sub db ::font-scale)
        width (flow/sub db ::text-width)]
    (case scale
      :l (if (= :wide width) (set-text-width db :narrow) db)
      :m (set-font-scale db :l)
      (set-font-scale db :m))))

(flow/reg-event ::set-font-scale set-font-scale)
(flow/reg-event ::set-text-width set-text-width)
(flow/reg-event ::scale-down scale-down)
(flow/reg-event ::scale-up scale-up)
