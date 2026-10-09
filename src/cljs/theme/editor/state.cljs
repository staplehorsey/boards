(ns theme.editor.state
  "Editing a board's color theme (the \"Edit color theme…\" dialog): each
  color of the theme is changed on the board as it is edited; Save changes
  keeps them and Cancel puts the theme back as it was. Original: cFg (opens
  the dialog with the board's theme as the draft; main.js:306407) and the
  dialog's events (306400-306500, 379100-379300).
  The library of custom themes: Save as custom theme keeps the board's theme as
  an item of the workspace's library folder (a :folder of :folder-type :library,
  made when the first is saved), and the Current theme list applies one to the
  board (Original: Wfj creates \"Theme from <board>\" in the library folder and
  sets the board's theme :lib-ref; Nfj lists the themes).
  Changes made to a library theme don't reach the boards that took it."
  (:require [app.root.state :as root]
            [app.snackbar.state]
            [app.transit :as transit]
            [file.model :as file]
            [items.model :as items-model]
            [items.state.tree :as tree]
            [items.url]
            [red.router]
            [items.state :as items]
            [items.state.ops :as ops]
            [board.object.state.render :as render]
            [clojure.string :as str]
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

;; ---------------------------------------------------------------------------
;; The library of custom themes

(defn- library-folder [db]
  (some #(when (and (= :folder (:item-type %)) (= :library (get-in % [:data :folder-type])) (not (items/deleted? %))) %)
        (items/all-items db)))

(flow/reg-sub ::library-themes
              ;; The custom themes, by name. (From the item store, not the whole db: not
              ;; worked out again after every change of the db, a pointer move's.)
              (fn [roots]
                (->> (items/all-items {:items roots})
                     (filter #(and (= :theme (:item-type %)) (get-in % [:data :library?]) (not (items/deleted? %))))
                     (sort-by #(str/lower-case (or (get-in % [:data :title]) "")))
                     vec))
              [:items.state/parent-roots])

(flow/reg-sub ::current-theme-name
              ;; The name of the theme the board uses: a library theme it took, else its own.
              (fn [db board-id]
                (let [saved (flow/sub db ::theme/saved-theme board-id)
                      lib (some-> (get-in saved [:lib-ref :item-id]) (->> (items/get-item db)))]
                  (cond lib (get-in lib [:data :title])
                        (seq (:colors saved)) "This board"
                        :else "Default theme"))))

(defn- ensure-library
  "[db library-folder]: the workspace's library folder, made when there is none."
  [db]
  (or (some->> (library-folder db) (vector db))
      (let [folder {:item-id (random-uuid) :parent-id (:active-workspace-id db) :item-type :folder :created (transit/now)
                    :access :readwrite :owned? true
                    :data {:name "Templates & color themes" :title "Templates & color themes" :folder-type :library}}
            db (-> (ops/upsert-item db folder) (items/init-items-parent folder))]
        [db (items/get-item db (:item-id folder))])))

(defn save-custom-theme
  "Keeps the board's theme as a custom theme in the library, named \"Theme from
  <board>\", and says so. Original: Wfj (with the dialog's Save as custom theme)."
  [db board-id]
  (let [board (items/get-item db board-id)
        data (explicit-theme (or (flow/sub db ::theme/draft board-id) (flow/sub db ::theme/saved-theme board-id)))
        [db library] (ensure-library db)
        theme (-> (dissoc data :lib-ref)
                  (assoc :library? true :title (str "Theme from " (items-model/item-label board))))
        item {:item-id (random-uuid) :parent-id (:item-id library) :item-type :theme :created (transit/now) :data theme}]
    (-> (ops/upsert-item db item)
        (flow/dispatch-next :app.snackbar.state/show-snackbar
                            {:title "Saved as a custom theme" :icon :check-square-outline-20
                             :icon-color "oklch(73% 0.108778 184)"}))))

(flow/reg-event ::save-custom-theme save-custom-theme)

(defn apply-library-theme
  "Gives the board the colors of library theme `theme-id` (nil: the default
  theme), as edits of its draft. Original: AFg (Nfj's rows)."
  [db board-id theme-id]
  (let [lib (when theme-id (items/get-item db theme-id))
        base (draft db board-id)
        keys (set (concat (keys (:colors base)) (keys (:colors (:data lib)))))
        data (cond-> (dissoc base :colors :lib-ref)
               lib (assoc :colors (:colors (:data lib)) :lib-ref {:item-id theme-id}))]
    (-> (theme/set-draft db board-id data)
        (update-in [::edit :touched] (fnil into #{}) keys)
        (render/render-objects-with-colors board-id keys []))))

(flow/reg-event ::apply-library-theme apply-library-theme)

(defn new-color-theme
  "Adds a theme named \"New color theme\" (the default colors) to the library
  folder `library-id`. Original: the library bar's New color theme (Loi)."
  [db library-id]
  (let [data (assoc (explicit-theme nil) :library? true :title "New color theme")]
    (ops/upsert-item db {:item-id (random-uuid) :parent-id library-id :item-type :theme :created (transit/now) :data data})))

(flow/reg-event ::new-color-theme new-color-theme)

(defn new-template
  "Adds an empty board flagged as a template to the library folder `library-id`
  and opens it. Original: the library bar's New template (Koi, Hoi)."
  [db library-id]
  (let [parent (items/get-item db library-id)
        board (-> (file/new-file parent :board {:title "New template"})
                  (assoc :stag 0)
                  (assoc-in [:data :template?] true)
                  (tree/with-default-order parent db))
        db (-> (ops/upsert-item db board)
               (items/init-items-parent board)
               (tree/index-item board))]
    (flow/dispatch-next db :red.router/go (flow/sub db :items.url/labeled-route board))))

(flow/reg-event ::new-template new-template)

(flow/reg-sub ::library-folder (fn [roots] (library-folder {:items roots})) [:items.state/parent-roots])
