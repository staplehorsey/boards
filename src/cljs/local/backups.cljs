(ns local.backups
  "Backup files of the local library: export (one board or everything, with
  referenced images) and restore. Port of src/local-navigation.js; the menu
  entries that call these live in the My boards menu."
  (:require [app.state.images]
            [clojure.string :as str]
            [local.browser-db :as browser-db]
            [local.library :as library]
            [uni.flow :as flow]))

(def backup-format "boards-backup-v1")

(defn- notify! [message]
  (.dispatchEvent js/window (js/CustomEvent. "local-backup-message" #js {:detail message})))

(defn- blob->base64 [blob]
  (js/Promise. (fn [resolve reject]
                 (let [reader (js/FileReader.)]
                   (set! (.-onload reader) #(resolve (second (str/split (.-result reader) #","))))
                   (set! (.-onerror reader) #(reject (.-error reader)))
                   (.readAsDataURL reader blob)))))

(defn- download! [filename text]
  (let [url (js/URL.createObjectURL (js/Blob. #js [text] #js {:type "application/json"}))
        a (js/document.createElement "a")]
    (set! (.-href a) url)
    (set! (.-download a) filename)
    (.click a)
    (js/setTimeout #(js/URL.revokeObjectURL url) 1000)))

(defn export!
  "Downloads a backup of board `board-id`, or of the whole library when nil."
  ([] (export! nil))
  ([board-id]
   (if (flow/sub @flow/app-db :app.state.images/uploads-in-progress)
     (notify! "Images are still uploading. Please wait before exporting a backup.")
     (-> (library/flush!)
         (.then (fn []
                  (if (library/pending?)
                    (notify! "Save is pending. Retry export after saving.")
                    (let [snapshot (clj->js (library/snapshot @flow/app-db 0 board-id))]
                      (-> (browser-db/assets)
                          (.then (fn [assets]
                                   (js/Promise.all
                                    (for [^js asset assets
                                          :when (or (nil? board-id)
                                                    (str/includes? (.-data snapshot) (str/replace (.-id asset) #"\.thumbnail$" "")))]
                                      (-> (blob->base64 (.-blob asset))
                                          (.then (fn [data] #js {:id (.-id asset) :type (.. asset -blob -type) :data data})))))))
                          (.then (fn [assets]
                                   (download! "boards-backup.json"
                                              (js/JSON.stringify #js {:format backup-format :document snapshot :assets (to-array assets)})))))))))
         (.catch #(notify! (.-message %)))))))

(defn- base64->blob [data type]
  (js/Blob. #js [(js/Uint8Array.from (js/atob data) #(.charCodeAt % 0))] #js {:type type}))

(defn- restore-file! [^js file ^js input]
  (-> (.text file)
      (.then (fn [text]
               (let [backup (js/JSON.parse text)]
                 (when-not (and (string? (.-format backup)) (.endsWith (.-format backup) "-backup-v1") (array? (.-assets backup)))
                   (throw (js/Error. "Unrecognized backup")))
                 (library/validate-snapshot! (.-document backup))
                 (if-not (js/confirm "Replace your current board library with this backup? Export a backup first if you want to keep the current library.")
                   (set! (.-value input) "")
                   (-> (library/flush!)
                       (.then (fn []
                                (when (library/pending?) (throw (js/Error. "Current save is pending")))
                                (let [restored (js/Object.assign #js {} (.-document backup)
                                                                 #js {:revision (max (js/Date.now) (inc (library/current-revision)))})
                                      assets (for [^js a (.-assets backup)] #js {:id (.-id a) :blob (base64->blob (.-data a) (.-type a))})]
                                  (-> (browser-db/restore restored (to-array assets))
                                      (.then (fn []
                                               (try (js/localStorage.setItem library/storage-key (js/JSON.stringify restored)) (catch :default _))
                                               (js/location.reload))))))))))))
      (.catch #(notify! (.-message %)))
      (.finally #(set! (.-value input) ""))))

(defonce ^:private input
  (let [el (js/document.createElement "input")]
    (set! (.-id el) "local-import-file")
    (set! (.-type el) "file")
    (set! (.-accept el) ".json,application/json")
    (set! (.-hidden el) true)
    (set! (.-onchange el) (fn [e] (when-let [file (aget (.. e -target -files) 0)] (restore-file! file el))))
    el))

(defn install!
  "Adds the hidden file input used to choose a backup to restore."
  []
  (.append js/document.body input))

(defn restore! [] (.click input))
