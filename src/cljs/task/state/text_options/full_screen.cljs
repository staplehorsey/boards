(ns task.state.text-options.full-screen
  "The text size and layout of a task's full-screen page: the font scale (:l,
  :m or :s) and the text width (:narrow or :wide), kept in the user's settings
  under [:task :full-screen], so every task page shows them. Built from the
  original's code (task.state.text-options.full-screen: font-scale R4j,
  text-width A2j, set-font-scale Ggl, set-text-width pem, scale-down,
  scale-up pym; main.js:272856-272890, 473761-473766); the offline
  reference never shows it. Like a doc's (page.text-options.state): text 20px
  with a 30px line at :l, 18px and 26px at :m, 16px and 22px at :s; the text
  column is 700px wide, 1050px with :wide."
  (:require [account.state.user :as user]
            [page.text-options.state :as page-options]
            [uni.flow :as flow]))

(flow/reg-sub ::font-scale
              (fn [data] (or (get-in data [:task :full-screen :font-scale]) :m))
              [::user/user-data []])

(flow/reg-sub ::text-width
              (fn [data] (or (get-in data [:task :full-screen :text-width]) :narrow))
              [::user/user-data []])

(flow/reg-sub ::metrics
              ;; The font size and line height, and the width of the column.
              (fn [{:keys [scale width]} _]
                (assoc (page-options/font-scales scale (page-options/font-scales :m))
                       :ideal-text-width (page-options/text-widths width 700)))
              {:scale [::font-scale] :width [::text-width]})

(defn set-font-scale [db scale] (user/update-user-data db [:task :full-screen :font-scale] scale))
(defn set-text-width [db width] (user/update-user-data db [:task :full-screen :text-width] width))

(defn scale-down
  "Text a step smaller: large, medium, small; then, at the smallest, the
  narrow column goes wide."
  [db]
  (let [scale (flow/sub db ::font-scale)
        width (flow/sub db ::text-width)]
    (case scale
      :s (if (= :narrow width) (set-text-width db :wide) db)
      :m (set-font-scale db :s)
      (set-font-scale db :m))))

(defn scale-up
  "Text a step larger: small, medium, large; then, at the largest, the wide
  column goes narrow."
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
