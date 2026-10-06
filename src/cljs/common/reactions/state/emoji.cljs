(ns common.reactions.state.emoji
  "The emoji set used by reactions and the text editor's emoji search.
  Original: common.reactions.state.emoji (main.js:223833-223910): the emoji
  data (emoji-mart's: categories, emojis by id, aliases, the sprite sheet's
  size) is fetched once from /s/data/emoji, and indexed by id; the workspace's
  custom emojis (xpd with vpd) come from the server (common.reactions.state)
  and are added to it as the picker's Custom category."
  (:require [common.reactions.state :as reactions]
            [lazy.state]
            [uni.flow :as flow]))

(def ^:private data-url "/s/data/emoji/emoji_51a60f2eb79a31b4b0c35bdfa598fca0.json")

(flow/reg-sub ::load-state (fn [db _] (get-in db [::root :load-state])))
(flow/reg-sub ::emojis (fn [db _] (get-in db [::root :emojis] {})))
(flow/reg-sub ::categories (fn [db _] (get-in db [::root :categories] [])))
(flow/reg-sub ::aliases (fn [db _] (get-in db [::root :aliases] {})))

(defn set-load-state
  "Original: nqd."
  [db state]
  (assoc-in db [::root :load-state] state))

(flow/reg-event ::set-load-state set-load-state)

(defn set-emojis
  "Indexes the loaded data by emoji id. Original: sqd (with rqd)."
  [db {:keys [emojis categories aliases sheet]}]
  (update db ::root assoc
          :emojis (into {} (map (fn [[id e]] [(name id) (assoc e :id (name id))])) emojis)
          :categories (vec categories)
          :aliases (into {} (map (fn [[k v]] [(name k) v])) aliases)
          :sheet sheet))

(flow/reg-event ::set-emojis set-emojis)

(defn load-emojis
  "Starts loading the emojis unless they are loaded or loading. Original: $W.xqd."
  [db]
  (if (get-in db [::root :load-state])
    db
    (do (-> (js/fetch data-url)
            (.then (fn [^js res] (if (.-ok res) (.json res) (throw (js/Error. (str "HTTP " (.-status res)))))))
            (.then (fn [data]
                     (flow/dispatch :lazy.state/set-loaded-modules ["emoji"])
                     (flow/dispatch ::set-emojis (js->clj data :keywordize-keys true))
                     (flow/dispatch ::set-load-state :success)))
            (.catch (fn [e]
                      (js/console.warn "Could not load emoji data." e)
                      (flow/dispatch ::set-load-state :error))))
        (assoc-in db [::root :load-state] :loading))))

(flow/reg-event ::load-emojis load-emojis)

;; The skin tone picked in the emoji picker. Original: Cqd (kept in the user's
;; preferences there).
(flow/reg-sub ::skin-tone (fn [db _] (get-in db [::root :skin])))

(defn set-skin-tone [db skin]
  (if skin (assoc-in db [::root :skin] skin) (update db ::root dissoc :skin)))

(flow/reg-event ::set-skin-tone set-skin-tone)

;; The workspace's custom emojis as emoji-mart's `custom` option: one
;; category, Custom, whose emojis are pictures. Original: vpd (used by xpd's
;; init call; none gives no category).
(defn custom-category
  "emoji-mart's custom categories for `custom-emojis` (as
  common.reactions.state lists them), or nil with none."
  [custom-emojis]
  (when (seq custom-emojis)
    [{:id "custom" :name "Custom"
      :emojis (mapv (fn [{:keys [id name url]}]
                      {:id id :name name :keywords [name] :skins [{:src url}]})
                    custom-emojis)}]))

(flow/reg-sub ::custom-category custom-category [::reactions/custom-emojis])

;; Every emoji by id: emoji-mart's, and the custom ones (by their ids), as
;; the picker's data holds them after init.
(flow/reg-sub ::all-emojis
              (fn [{:keys [emojis custom]}]
                (into emojis (map (fn [e] [(:id e) (assoc e :custom? true)])) custom))
              {:emojis [::emojis] :custom [::reactions/custom-emojis]})
