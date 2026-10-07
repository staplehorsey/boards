(ns page.import-markdown
  "Markdown files dropped into a folder become docs, one per file, named
  after the file: headings, lists, checklists, quotes, fenced code and the
  inline marks are read (editor.core.model.ser.mrkdwn), and a front matter
  block (--- key: value ---) becomes a callout per line, \"key: \" in bold.
  The files are read one after another, with a progress bar over the
  folder; one over 1 MB is skipped (\"File too large to import\"), one that
  can't be read says so (\"Could not import file\"). Original:
  page.state.import-markdown (import-markdown-files: ppi, opi, npi, kpi, mpi
  and the progress overlay qpi; main.js:354927-355000, 508304-508340).

      {::progress {folder-id {:total n :left n}}}"
  (:require [app.snackbar.state]
            [clojure.string :as str]
            [editor.core.model.nodes :as nodes]
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [file.model :as file]
            [file.state.create :as create]
            [items.state :as items]
            [page.state]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def max-bytes "Original: 1048576." (* 1024 1024))

(defn markdown-file?
  "Original: ppi (by the name's extension, md or markdown)."
  [^js f]
  (boolean (re-find #"(?i)\.(md|markdown)$" (.-name f))))

(def ^:private front-matter-re #"^---\n([\s\S]*?)\n---\n?")
(def ^:private key-value-re #"^([^:]+):\s*(.*)$")

(defn- front-matter
  "The text's front matter lines and the rest, when it has a front matter
  with a key: value line in it. Original: Sgn and jpi."
  [text]
  (if-let [[whole inner] (re-find front-matter-re text)]
    (if (some #(re-find key-value-re %) (str/split-lines inner))
      [(remove str/blank? (str/split-lines inner)) (subs text (count whole))]
      [nil text])
    [nil text]))

(defn- front-matter-block
  "A callout of a front matter line. Original: kpi."
  [line]
  (let [leaves (if-let [[_ k v] (re-find key-value-re line)]
                 (cond-> [{:text (str k ": ") :marks [:b]}] (seq v) (conj {:text v :marks []}))
                 [{:text line :marks []}])]
    {:tag :p :callout-level 1 :callout-icon "alert-circle-i" :leaves leaves}))

(defn blocks
  "The blocks of a markdown file's text."
  [text]
  (let [text (str/replace (str text) "\r\n" "\n")
        [front body] (front-matter text)]
    (into (mapv front-matter-block front)
          (remove #(and (= :p (:tag %)) (empty? (:leaves %)) (zero? (:quote-level % 0))))
          (mrkdwn/parse-blocks body {:structure? true}))))

(defn- content
  "A doc's content: its title and `blocks`."
  [title blocks]
  (second
   (reduce (fn [[prev out] {:keys [tag indent checked? leaves] :as b}]
             (let [k (str-index/key-between prev nil)]
               [k (assoc out (random-uuid)
                         (cond-> (merge (select-keys b [:quote-level :callout-level :callout-icon :syntax])
                                        {:tag (or tag :p) :idx k :content (nodes/build leaves)})
                           (pos? (or indent 0)) (assoc :indent indent)
                           (= :checklist tag) (assoc :checked? (boolean checked?))))]))
           [nil {(random-uuid) {:tag :title :content (nodes/build [{:text title :marks []}])}}]
           blocks)))

(defn import-text
  "A doc in folder `parent-id` from markdown `text` of file `name`. Original: mpi."
  [db parent-id name text]
  (if-let [parent (items/get-item db parent-id)]
    (let [title (str/replace name #"\.[^/.]+$" "")
          item (file/new-file parent :page {:title title})
          db (create/create-file db item nil {:skip-visit? true})]
      (page.state/save db (assoc-in (or (items/get-item db (:item-id item)) item) [:data :content] (content title (blocks text)))))
    db))

(flow/reg-event ::import-text import-text)

(flow/reg-sub ::progress (fn [db folder-id] (get-in db [::progress folder-id])))

(flow/reg-event ::started (fn [db folder-id n] (assoc-in db [::progress folder-id] {:total n :left n})))
(flow/reg-event ::one-done
                ;; Original: nwc.
                (fn [db folder-id]
                  (let [left (dec (get-in db [::progress folder-id :left] 1))]
                    (if (pos? left) (assoc-in db [::progress folder-id :left] left) (update db ::progress dissoc folder-id)))))

(defn- import-next! [folder-id files]
  (when-let [^js f (first files)]
    (let [next! (fn [] (flow/dispatch ::one-done folder-id) (import-next! folder-id (rest files)))]
      (if (> (.-size f) max-bytes)
        (do (flow/dispatch :app.snackbar.state/show-snackbar {:title "File too large to import" :description (.-name f)})
            (next!))
        (let [r (js/FileReader.)]
          (set! (.-onloadend r)
                (fn []
                  (try
                    (if (string? (.-result r))
                      (flow/dispatch ::import-text folder-id (.-name f) (.-result r))
                      (flow/dispatch :app.snackbar.state/show-snackbar {:title "Could not import file" :description (.-name f)}))
                    (catch :default e
                      (js/console.error "Error importing markdown file" e)
                      (flow/dispatch :app.snackbar.state/show-snackbar {:title "Could not import file" :description (.-name f)}))
                    (finally (next!)))))
          (.readAsText r f))))))

(defn import-files!
  "Imports markdown `files` into folder `folder-id`, one after another.
  Original: import-markdown-files (opi with npi)."
  [files folder-id]
  (let [files (vec (filter markdown-file? files))]
    (when (seq files)
      (flow/dispatch-sync ::started folder-id (count files))
      (import-next! folder-id files))))
