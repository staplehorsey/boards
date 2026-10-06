(ns common.reactions.state
  "The workspace's custom emojis: pictures its members add, used in reactions
  and (as the picker's Custom category) anywhere the emoji picker opens.
  Original: common.reactions.state (fetch-custom-emojis, set-custom-emojis,
  add-custom-emoji, custom-emoji, custom-emoji-url; main.js:198895-198975 and
  434544-434660).
  With a server (docs/SERVER.md, `emoji.*`) each workspace has its list; the
  local library has no workspace to share them with, so there are none.
  An emoji's id as the picker and reactions use it is `emoji-id-<uuid>`, the
  original's form."
  (:require [app.api :as api]
            [app.snackbar.state]
            [uni.flow :as flow]
            [workspace.state.get]))

(def id-prefix "emoji-id-")

(defn emoji-id
  "The id reactions and the picker use for the server's emoji `emoji-id`."
  [emoji-id]
  (str id-prefix emoji-id))

(defn custom-emoji-id? [id] (and (string? id) (.startsWith ^string id id-prefix)))

(defn- active-workspace-id [db] (flow/sub db :workspace.state.get/active-workspace-id))

(defn- normalize
  "An emoji as the server lists it, with the id the picker uses."
  [{:keys [emoji-id] :as emoji}]
  (assoc emoji :id (str id-prefix emoji-id)))

(defn set-custom-emojis
  "Records the custom emojis of `workspace-id` (server answers), by name.
  Original: g0j."
  [db workspace-id emojis]
  (-> db
      (assoc-in [::custom-emojis workspace-id] (vec (sort-by :name (map normalize emojis))))
      (assoc-in [::loading? workspace-id] false)))

(flow/reg-event ::set-custom-emojis set-custom-emojis)

(flow/reg-sub ::custom-emojis
              (fn [db] (get-in db [::custom-emojis (active-workspace-id db)] [])))

(flow/reg-sub ::fetch-custom-emojis-loading?
              (fn [db] (boolean (get-in db [::loading? (active-workspace-id db)]))))

(flow/reg-sub ::custom-emoji
              ;; The custom emoji with id `id` (`emoji-id-<uuid>`) or name `id`.
              (fn [emojis id] (some #(when (or (= id (:id %)) (= id (:name %))) %) emojis))
              [::custom-emojis])

(flow/reg-sub ::custom-emoji-url
              (fn [emoji _id] (:url emoji))
              {:emoji [::custom-emoji]})

(defn fetch-custom-emojis
  "Reads the active workspace's custom emojis, once unless `force?` (a change
  was announced). Original: wDk (a GET of emojis?workspace-id=)."
  [db & [force?]]
  (let [w (active-workspace-id db)]
    (if (and w (api/server-mode?)
             (not (get-in db [::loading? w]))
             (or force? (not (contains? (::custom-emojis db) w))))
      (do (-> (api/call! "emoji.list" {:workspace-id w})
              (.then #(flow/dispatch ::set-custom-emojis w %))
              (.catch (fn [_] (flow/dispatch ::set-custom-emojis w []))))
          (assoc-in db [::loading? w] true))
      db)))

(flow/reg-event ::fetch-custom-emojis fetch-custom-emojis)

(defn- snackbar! [m] (flow/dispatch :app.snackbar.state/show-snackbar m))

(def ^:private emoji-name-pattern
  "A valid name. Original: QPb."
  #"^[a-z0-9_-]{2,32}$")

(defn valid-name? [name] (boolean (and (string? name) (re-matches emoji-name-pattern name))))

(defn- upload-picture
  "A promise of the asset id of `file` once uploaded: the presigned PUT of the
  original's code, answered by the server as {:asset-id :upload-url}."
  [workspace-id ^js file]
  (-> (api/call! "bucket.presign" {:workspace-id workspace-id :type (.-type file) :content-type (.-type file)})
      (.then (fn [{:keys [asset-id upload-url]}]
               (-> (js/fetch upload-url #js {:method "PUT" :body file :headers #js {"Content-Type" (.-type file)}})
                   (.then (fn [^js res]
                            (if (.-ok res) asset-id (throw (ex-info "upload failed" {:status (.-status res)}))))))))))

(defn add-custom-emoji
  "Adds the picture `file` as the custom emoji `name`; `on-done` is called
  with nil, or with an error message. Original: nVb (emoji.create)."
  [db name ^js file on-done]
  (let [w (active-workspace-id db)]
    (-> (upload-picture w file)
        (.then (fn [asset-id]
                 (api/call! "emoji.create" {:workspace-id w :name name :asset-id asset-id})))
        (.then (fn [_]
                 (flow/dispatch ::fetch-custom-emojis true)
                 (when on-done (on-done nil))))
        (.catch (fn [e]
                  (when on-done
                    (on-done (or (get-in e [:body :message]) (ex-message e) "Could not add the emoji."))))))
    db))

(flow/reg-event ::add-custom-emoji add-custom-emoji)

(defn delete-custom-emojis
  "Deletes the custom emojis `emoji-ids` (the server's ids), then says how
  many went. Original: uWb with rWb (the \"n emojis deleted\" snackbar)."
  [db emoji-ids]
  (let [w (active-workspace-id db)
        n (count emoji-ids)]
    (-> (api/call! "emoji.delete" {:workspace-id w :emoji-ids (vec emoji-ids)})
        (.then (fn [{:keys [deleted]}]
                 (flow/dispatch ::fetch-custom-emojis true)
                 (snackbar! (if (pos? (or deleted 0))
                              {:id :delete-emojis :title (str deleted " emoji" (when (> deleted 1) "s") " deleted")
                               :icon :check-square-outline-20 :icon-color "oklch(73% 0.108778 184)"}
                              {:id :delete-emojis :title "Failed to delete emojis" :icon :alert-triangle-20
                               :icon-color "oklch(70% 0.1776 16)"}))))
        (.catch (fn [_]
                  (snackbar! {:id :delete-emojis :title (str "Failed to delete emoji" (when (> n 1) "s"))
                              :icon :alert-triangle-20 :icon-color "oklch(70% 0.1776 16)"}))))
    db))

(flow/reg-event ::delete-custom-emojis delete-custom-emojis)
