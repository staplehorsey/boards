(ns board.clipboard.apps
  "Pasting what another app (Miro, Excalidraw, Lucidchart, Figma) wrote on the clipboard. Each
  has a namespace under board.clipboard.apps with the same two functions:
    (read-clip clip)       what the clipboard ({:text :html}) holds of that app's data: nil when
                           it holds none, {:error {:reason kw}} when it can't be used, else the
                           data to convert;
    (convert db vk data)   its objects for the board of `vk`: {:objects [...] :copy-id id
                           :table-items [...]}, nil when there is nothing to make of it
                           (the head and row items of the tables among the objects).
  They are tried in the order the original does (A4b). Original: the :board method of nsd (the
  clipboard's apps), with Ard for the messages."
  (:require [app.snackbar.state :as snackbar]
            [board.clipboard.apps.excalidraw :as excalidraw]
            [board.clipboard.apps.figma :as figma]
            [board.clipboard.apps.lucid :as lucid]
            [board.clipboard.apps.miro :as miro]
            [board.clipboard.state :as state]
            [icon.state]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(def ^:private apps
  [{:read-clip miro/read-clip :convert miro/convert}
   {:read-clip figma/read-clip :convert figma/convert}
   {:read-clip lucid/read-clip :convert lucid/convert}
   {:read-clip excalidraw/read-clip :convert excalidraw/convert}])

(def ^:private messages
  "What a refused paste says. Original: Ard."
  {:too-deep "Clipboard data exceeds the nesting limit of 32 levels."
   :invalid-hierarchy "The selection contains invalid or excessively nested groups."
   :too-large "The selection is too large to import. Try copying fewer objects."
   :invalid-envelope "The clipboard data wrapper is malformed or unsupported."
   :invalid-data "The clipboard data could not be decoded or parsed."
   :invalid-host "The clipboard data declares an unexpected source."
   :unsupported-version "The clipboard data uses an unsupported format version."
   :invalid-objects "The clipboard data does not contain a valid object list."
   :no-supported-objects "The selection contains no supported objects with usable geometry."
   :conversion-failed "The clipboard data was decoded, but converting its objects failed."})

(defn- refuse [db reason]
  (snackbar/show-warning db {:title "Couldn't paste selection"
                             :description (get messages reason "The clipboard data could not be imported.")
                             :duration 10000}))

(declare paste)

(defn- wait-for-icons
  "`db` with the paste of `clip` put off until the icon library has loaded (or five seconds have gone, if it
  doesn't): a chart's icons are the library's. Original: t6f."
  [db vk clip]
  (let [id (random-uuid)]
    (-> db
        (update ::waiting-lucid-pastes (fnil conj []) {:id id :viewport-key vk :clip clip})
        (flow/dispatch-delayed 5000 ::paste-waiting id))))

(defn- paste-waiting
  "`db` with the pastes that wait for the icon library (that of `id`, else all of them) made, whether it has loaded
  or not. Original: r6f."
  [db & [id]]
  (let [waiting (::waiting-lucid-pastes db)
        mine? #(or (nil? id) (= id (:id %)))]
    (reduce (fn [db {:keys [viewport-key clip]}] (or (paste db viewport-key (assoc clip :icon-index-waited? true)) db))
            (assoc db ::waiting-lucid-pastes (vec (remove mine? waiting)))
            (filter mine? waiting))))

(flow/reg-event ::paste-waiting paste-waiting)

(hooks/add-hook :icon.state/did-load-index-hook ::paste-waiting
                (fn [db & _] (if (seq (::waiting-lucid-pastes db)) (paste-waiting db) db)))

(defn paste
  "The board `db` with what the clipboard holds of another app's objects pasted, nil when it holds none
  (or only data that can't be read, with files to paste instead)."
  [db vk {:keys [pos files? icon-index-waited?] :as clip}]
  (when-let [[app data] (some (fn [app] (when-let [data ((:read-clip app) clip)] [app data])) apps)]
    (if-let [reason (get-in data [:error :reason])]
      ;; Data that can't be read is only complained of when there is nothing else to paste (D4b).
      (when-not files? (refuse db reason))
      (let [{:keys [objects error] :as made} ((:convert app) db vk data)]
        (cond
          (:reason error) (refuse db (:reason error))
          (empty? objects) (refuse db :no-supported-objects)
          (and (:icon-index-missing? made) (not icon-index-waited?)) (wait-for-icons db vk clip)
          :else (state/paste-objects db vk (assoc made :to-pos pos :external-origin? true)))))))
