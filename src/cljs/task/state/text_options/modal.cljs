(ns task.state.text-options.modal
  "The text size and layout of a task opened in a modal: the font scale (:m or
  :s) and the text width (:normal or :wide), kept in the user's settings under
  [:task], so every task modal shows them. Built from the original's code
  (task.state.text-options.modal: font-scale BZj, text-width ogm,
  set-font-scale z_j, set-text-width Ctk, scale-down, scale-up nMk;
  main.js:272890-272911, 473767-473771); the offline reference never shows it.
  The scale steps are a note modal's (board.plan.note.editor.state.text-options):
  smaller is the small size, then the wide column; larger is the medium size,
  then the normal column."
  (:require [account.state.user :as user]
            [board.plan.note.editor.state.text-options :as note-options]
            [page.text-options.state :as page-options]
            [uni.flow :as flow]))

(flow/reg-sub ::font-scale
              (fn [data] (or (get-in data [:task :font-scale]) :m))
              [::user/user-data []])

(flow/reg-sub ::text-width
              (fn [data] (or (get-in data [:task :text-width]) :normal))
              [::user/user-data []])

(flow/reg-sub ::metrics
              (fn [{:keys [scale width]} _]
                (assoc (page-options/font-scales (if (= :s scale) :s :m))
                       :ideal-text-width (note-options/text-widths width 574)))
              {:scale [::font-scale] :width [::text-width]})

(defn set-font-scale [db scale] (user/update-user-data db [:task :font-scale] scale))
(defn set-text-width [db width] (user/update-user-data db [:task :text-width] width))

(defn scale-down
  "Text smaller: the small size; at the small size, the normal column goes wide."
  [db]
  (if (= :s (flow/sub db ::font-scale))
    (if (= :normal (flow/sub db ::text-width)) (set-text-width db :wide) db)
    (set-font-scale db :s)))

(defn scale-up
  "Text larger: the medium size; at the medium size, the wide column goes normal."
  [db]
  (if (= :m (flow/sub db ::font-scale))
    (if (= :wide (flow/sub db ::text-width)) (set-text-width db :normal) db)
    (set-font-scale db :m)))

(flow/reg-event ::set-font-scale set-font-scale)
(flow/reg-event ::set-text-width set-text-width)
(flow/reg-event ::scale-down scale-down)
(flow/reg-event ::scale-up scale-up)
