(ns theme.editor.state
  "Editing a board's color theme (the \"Edit color theme…\" dialog): each
  color of the theme is changed on the board as it is edited; Save changes
  keeps them and Cancel puts the theme back as it was. Original: cFg (opens
  the dialog with the board's theme as the draft; main.js:306407) and the
  dialog's events (306400-306500, 379100-379300).
  TODO(port): the library of custom themes (Save as custom theme, and the
  Current theme list): the original keeps them in the workspace's library
  folder, which the local library doesn't have."
  (:require [app.root.state :as root]
            [board.object.state.render :as render]
            [red.color :as color]
            [theme.model :as model]
            [theme.state :as theme]
            [uni.flow :as flow]))

;; {::edit {:board-id id :original saved-theme-data :touched #{color-keys}}}

(flow/reg-sub ::edit (fn [db] (::edit db)))
(flow/reg-sub ::changes-made? (fn [db] (boolean (seq (get-in db [::edit :touched])))))

(defn open
  "Opens the dialog for board `board-id`."
  [db board-id]
  (-> db
      (assoc ::edit {:board-id board-id :original (flow/sub db ::theme/saved-theme board-id) :touched #{}})
      (root/set-modal-view ::dialog {:board-id board-id})))

(flow/reg-event ::show-theme-editor open)

(defn- explicit-color
  "A theme color as the dialog saves it: its hex code, whether text on it is dark, and its name."
  [theme k]
  (let [c (model/theme-color theme k)
        ;; The neutrals have no color of their own in the saved theme.
        css (when-not (contains? model/neutral-keys k) (:css-color c))]
    (cond-> {:name (:name c)}
      css (assoc :css-color (let [[h s v] @(color/->hsva css)] (color/hsv->hex h s v))
                 :dark-text? (boolean (model/dark-text? theme k))))))

(defn- explicit-theme
  "The whole resolved theme as saved data: the dialog's draft is every color of the theme (cFg)."
  [saved]
  (let [theme (model/resolve-theme saved)]
    (assoc (or saved {}) :colors (into {} (for [k (keys (:colors theme))] [k (explicit-color theme k)])))))

(defn- touch [db board-id k]
  (-> (update-in db [::edit :touched] (fnil conj #{}) k)
      (render/render-objects-with-colors board-id [k] [])))

(defn- draft [db board-id]
  (or (flow/sub db ::theme/draft board-id) (explicit-theme (flow/sub db ::theme/saved-theme board-id))))

(defn set-color
  "Sets color `k` of the draft to the hsv color. Original: cDc, as the palette's editor uses it."
  [db board-id k [h s v]]
  (-> db
      (theme/set-draft board-id (update-in (draft db board-id) [:colors k] assoc
                                           :css-color (color/hsv->hex h s v) :dark-text? (color/hsv-dark-text? h s v)))
      (touch board-id k)))

(flow/reg-event ::set-hsv-color set-color)

(defn set-color-name
  "Renames color `k` of the draft."
  [db board-id k name]
  (-> db
      (theme/set-draft board-id (assoc-in (draft db board-id) [:colors k :name] name))
      (touch board-id k)))

(flow/reg-event ::set-color-name set-color-name)

(defn- close [db]
  (let [{:keys [board-id touched]} (::edit db)]
    (-> db
        (theme/set-draft board-id nil)
        (render/render-objects-with-colors board-id touched [])
        (dissoc ::edit)
        root/close-modal)))

(defn cancel
  "Closes the dialog; the theme stays as it was."
  [db]
  (close db))

(flow/reg-event ::cancel-editing cancel)

(defn save
  "Closes the dialog, keeping the theme as edited."
  [db]
  (let [{:keys [board-id touched]} (::edit db)
        data (flow/sub db ::theme/draft board-id)]
    (close (cond-> db (and data (seq touched)) (theme/save-theme board-id data)))))

(flow/reg-event ::finish-editing save)
