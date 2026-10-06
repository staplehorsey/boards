(ns theme.state
  "The theme of a board or page: a :theme child item whose data is the saved
  theme, merged over the defaults (theme.model/resolve-theme). Custom colors
  are added to it, edited, deleted and restored here. Original: theme.state
  (main.js:210300-210400, 442777-442815)."
  (:require [app.transit :as transit]
            [items.state :as items]
            [items.state.ops :as ops]
            [red.color :as color]
            [theme.model :as m]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(flow/reg-sub ::theme-item-id :theme-item-id (fn [parent-id] [::items/parent-woc parent-id]))

(flow/reg-sub ::theme-item
              (fn [{:keys [items theme-item-id]}] (get items theme-item-id))
              (fn [parent-id] {:items [::items/parent-children parent-id]
                               :theme-item-id [::theme-item-id parent-id]}))

;; While the board's color theme is edited (theme.editor.state), its draft is the theme.
(flow/reg-sub ::draft (fn [db parent-id] (get-in db [::drafts parent-id])))
(defn set-draft [db parent-id data] (if data (assoc-in db [::drafts parent-id] data) (update db ::drafts dissoc parent-id)))
(flow/reg-sub ::saved-theme
              (fn [{:keys [item draft]}] (or draft (:data item)))
              (fn [parent-id] {:item [::theme-item parent-id] :draft [::draft parent-id]}))

(defn font-family [item] (get-in item [:data :font-family]))

(flow/reg-sub ::theme
              (fn [{:keys [saved-theme font-family]}] (assoc (m/resolve-theme saved-theme) :font-family font-family))
              (fn [parent-id] {:saved-theme [::saved-theme parent-id]
                               :font-family [::items/item-f parent-id font-family]}))

;; ---------------------------------------------------------------------------
;; Custom colors

(flow/reg-sub ::picker-colors-ordered
              ;; The picker's colors followed by the theme's custom colors. Original: TCc (TGb).
              (fn [theme] (into m/picker-colors (m/custom-color-keys theme)))
              (fn [parent-id] [::theme parent-id]))

(def ^:private max-custom-colors "Original: the limit in QFg." 40)

(defn save-theme
  "Saves `data` as board `parent-id`'s theme item, adding the item when there
  isn't one, and notes the theme on the board. Original: XCc (with UCc and JGb)."
  [db parent-id data]
  (let [item-id (flow/sub db ::theme-item-id parent-id)
        existing (when item-id (get (flow/sub db ::items/parent-children parent-id) item-id))
        item (if existing
               (assoc existing :data data)
               {:item-id (random-uuid) :parent-id parent-id :item-type :theme :created (transit/now) :data data})]
    (-> (ops/upsert-item db item)
        (assoc-in [:items parent-id :woc :theme-item-id] (:item-id item))
        (ops/update-item parent-id update :data
                         #(-> % (assoc :theme-id (:item-id item))
                              (cond-> (nil? (:lib-ref data)) (assoc :has-own-theme? true)
                                      (:lib-ref data) (dissoc :has-own-theme?)))))))

(defn- new-custom-color
  "A custom color after the last one, random unless `base` gives its css
  color. Original: XGb."
  [theme base]
  (let [last-idx (some->> (m/custom-color-keys theme) peek (m/theme-color theme) :idx)
        [h s v] [(rand) (+ 0.4 (rand 0.4)) (+ 0.5 (rand 0.4))]]
    (merge {:name "Custom color" :css-color (color/hsv->hex h s v) :dark-text? (color/hsv-dark-text? h s v)
            :custom? true :idx (str-index/key-between last-idx nil)}
           base)))

(defn add-custom-color
  "Adds a custom color to board `parent-id`'s theme, from color `base-key`
  when given, and remembers its key. Original: QFg."
  ([db parent-id] (add-custom-color db parent-id nil))
  ([db parent-id base-key]
   (let [saved (or (flow/sub db ::saved-theme parent-id) {})
         theme (m/resolve-theme saved)
         css (when base-key (get-in theme [:colors base-key :css-color]))
         base (when css {:css-color css :dark-text? (m/dark-text? theme base-key)})]
     (if (< (count (m/custom-color-keys theme)) max-custom-colors)
       (let [k (keyword (str "custom-" (random-uuid)))]
         (-> (save-theme db parent-id (assoc-in saved [:colors k] (new-custom-color theme base)))
             (assoc ::last-added-custom-color k)))
       db))))

(flow/reg-event ::add-custom-color add-custom-color)
(flow/reg-sub ::last-added-custom-color (fn [db] (::last-added-custom-color db)))

(defn- update-saved-color [db parent-id k f]
  (let [saved (or (flow/sub db ::saved-theme parent-id) {})
        theme (m/resolve-theme saved)]
    (if-let [c (m/theme-color theme k)]
      (save-theme db parent-id (assoc-in saved [:colors k] (f (merge c (get-in saved [:colors k])))))
      db)))

(defn set-hsv-color
  "Sets custom color `k` to the hsv color [h s v] (each 0..1), with the text
  color that reads on it. Original: cDc."
  [db parent-id k [h s v]]
  (update-saved-color db parent-id k #(assoc % :css-color (color/hsv->hex h s v) :dark-text? (color/hsv-dark-text? h s v))))

(flow/reg-event ::set-hsv-color-for-file set-hsv-color)

(defn delete-custom-color
  "Marks custom color `k` deleted. Original: dDc (VGb)."
  [db parent-id k]
  (update-saved-color db parent-id k #(cond-> % (m/custom? %) (assoc :deleted (transit/now)))))

(flow/reg-event ::delete-custom-color delete-custom-color)

(defn restore-custom-color
  "Original: eDc."
  [db parent-id k]
  (update-saved-color db parent-id k #(dissoc % :deleted)))

(flow/reg-event ::restore-custom-color restore-custom-color)
