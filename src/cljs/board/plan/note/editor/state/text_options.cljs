(ns board.plan.note.editor.state.text-options
  "The text size and width of a note's description editor, kept in the user's
  settings under :note, so every note shows them. Original:
  board.plan.note.editor.state.text-options (font-scale v6k, set-font-scale
  A2l, text-width u2l, set-text-width Mbl, scale-down ULl, scale-up ITm;
  main.js:314423-314452, 492169-492174).
  The editor's theme follows both (a3g, main.js:314453): the modal's text
  column is 574px wide (the task-modal theme), 916px with :wide (task-text/wide:
  1026 less the 55px gutters); the text is the doc theme's medium size (18px
  text, 26px lines), or its small one (16px, 22px)."
  (:require [account.state.user :as user]
            [page.text-options.state :as page-options]
            [uni.flow :as flow]))

(def text-widths
  "The width of the text column by text width. Original: the task-modal
  theme's ideal-text-width and task-text/wide (1026 - 2 * 55)."
  {:normal 574 :wide 916})

(flow/reg-sub ::font-scale
              ;; Original: V2g (:m unless set).
              (fn [data] (or (get-in data [:note :font-scale]) :m))
              [::user/user-data []])

(flow/reg-sub ::text-width
              ;; Original: X2g (:normal unless set).
              (fn [data] (or (get-in data [:note :text-width]) :normal))
              [::user/user-data []])

(flow/reg-sub ::metrics
              ;; The font size and line height, and the width of the column
              ;; (the page theme's :s, else its :m, as a3g chooses).
              (fn [{:keys [scale width]} _]
                (assoc (page-options/font-scales (if (= :s scale) :s :m))
                       :ideal-text-width (text-widths width 574)))
              {:scale [::font-scale] :width [::text-width]})

(defn set-font-scale
  "Original: W2g (QF with [:note :font-scale])."
  [db scale]
  (user/update-user-data db [:note :font-scale] scale))

(defn set-text-width
  "Original: Y2g (QF with [:note :text-width])."
  [db width]
  (user/update-user-data db [:note :text-width] width))

(defn scale-down
  "Text smaller: the small size; at the small size, the normal column goes
  wide. Original: Z2g."
  [db]
  (if (= :s (flow/sub db ::font-scale))
    (if (= :normal (flow/sub db ::text-width)) (set-text-width db :wide) db)
    (set-font-scale db :s)))

(defn scale-up
  "Text larger: the medium size; at the medium size, the wide column goes
  normal. Original: $2g."
  [db]
  (if (= :m (flow/sub db ::font-scale))
    (if (= :wide (flow/sub db ::text-width)) (set-text-width db :normal) db)
    (set-font-scale db :m)))

(flow/reg-event ::set-font-scale set-font-scale)
(flow/reg-event ::set-text-width set-text-width)
(flow/reg-event ::scale-down scale-down)
(flow/reg-event ::scale-up scale-up)
