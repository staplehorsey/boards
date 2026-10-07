(ns editor.ref.plugins.search-menu.state
  "The search menu of the editor: typing @ (or [[) opens a list of what the
  text after it can name, and picking one puts a mention in the text, an
  element [:ref {:user-id id} \"@Name\"] (or {:team-id id}, {:item-id id}) that
  the text of the menu's query was. The menu of the Emoji item of the slash menu
  is the same menu for :emoji. Original: editor.ref.plugins.search-menu.state
  (begin-search, search-trigger, item-results, users, insert-ref,
  insert-result, close, open; main.js:228060-228330).
  What a mention can name: the people and teams the server suggests for the
  item written in (items.state.mention-suggestions; none without a server),
  and, with a server, the files of the workspace (from the items the app
  holds). Without one the menu is empty, as the reference's is offline."
  (:require [app.api]
            [clojure.string :as str]
            [common.reactions.state.emoji]
            [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [items.model :as items-model]
            [items.state :as items]
            [items.state.mention-suggestions :as suggestions]
            [uni.flow :as flow]))

(def max-query "The longest query the menu stays open for." 40)

(flow/reg-sub ::open (fn [db _] (::open db)))

(defn- caret-offset
  "Where the caret of the editor is in its block `block-id`: where the last edit left it (the
  keys that move it otherwise close the menu)."
  [db block-id]
  (let [c (input/caret db)
        focus (if (map? c) (:focus c) c)]
    (when (and (vector? focus) (= block-id (first focus))) (second focus))))

(defn query
  "What is typed after the trigger of open menu `open`, or nil when the caret
  is not in it."
  [db {:keys [vk editor-id block-id start trigger] :as open}]
  (when-let [o (and open (input/object db vk editor-id))]
    (let [text (nodes/text (input/block-content o block-id))
          caret (caret-offset db block-id)
          from (+ start (count trigger))]
      (when (and caret (>= caret from) (<= caret (count text))
                 (str/starts-with? (subs text start) trigger))
        (let [q (subs text from caret)]
          (when (and (<= (count q) max-query) (not (str/includes? q "\n")))
            q))))))

(defn- file-items [db current-id q]
  (let [q (str/lower-case (or q ""))]
    (->> (items/all-items db)
         (filter #(and (= :file (:item-type %)) (not (:deleted %)) (not= current-id (:item-id %))
                       (some-> (items-model/item-label %) str/lower-case (str/includes? q))))
         (sort-by #(or (items-model/item-label %) ""))
         (take 8))))

(def ^:private max-emojis 40)

(defn- emoji-native
  "The text of `emoji` in the skin tone `skin` (1-6) when it has one, else its first."
  [{:keys [skins]} skin]
  (:native (or (when skin (get skins (dec skin))) (first skins))))

(defn- emoji-results
  "The emoji the letters `q` name: those whose id begins with them (by id), then
  those a word of whose name does (by name), each with its picture and name."
  [db q]
  (let [emojis (flow/sub db :common.reactions.state.emoji/emojis)
        skin (flow/sub db :common.reactions.state.emoji/skin-tone)
        q (str/lower-case q)
        words-start? (fn [name] (some #(str/starts-with? % q) (str/split (str/lower-case (or name "")) #"[\s-]+")))
        by-id (->> (vals emojis) (filter #(str/starts-with? (str (:id %)) q)) (sort-by :id))
        by-name (->> (vals emojis) (filter #(and (not (str/starts-with? (str (:id %)) q)) (words-start? (:name %)))) (sort-by :name))]
    (when (seq q)
      (->> (concat by-id by-name)
           (take max-emojis)
           (keep #(when-let [n (emoji-native % skin)]
                    {:group :emoji :title (or (:name %) (:id %)) :native n :id (:id %)}))))))

(defn results
  "What the open menu offers for its query: [{:group :title :kind … :attrs :text}]."
  [db]
  (when-let [{:keys [editor-id mode] :as open} (::open db)]
    (let [q (query db open)]
      (when q
        (if (= :emoji mode)
          (emoji-results db q)
          (let [people (for [{:keys [kind name email user-id team-id]} (flow/sub db ::suggestions/suggestions editor-id)]
                         {:group :people :title name :subtitle email :kind kind
                          :attrs (if (= :team kind) {:team-id team-id} {:user-id user-id})
                          :text (str "@" name)})
                files (when (flow/sub db :app.api/server-mode?)
                        (for [item (file-items db editor-id q)]
                          {:group :files :title (items-model/item-label item) :kind :item
                           :attrs {:item-id (:item-id item)} :text (items-model/item-label item)
                           :icon (if (= :page (get-in item [:data :file-type])) :file-doc-outline-2-20 :file-outline-board-20)}))]
            (vec (concat (when-not (= "[[" (:trigger open)) people) files))))))))

(flow/reg-sub ::results (fn [db _] (results db)))

(defn open
  "Opens the menu for the text typed at `start` of block `block-id` in editor
  `editor-id`: `trigger` is what opened it (@, [[ or :), `mode` :mention or :emoji."
  [db vk editor-id block-id start trigger mode]
  (-> db
      (assoc ::open {:vk vk :editor-id editor-id :block-id block-id :start start :trigger trigger :mode mode :selected 0})
      (as-> db (if (= :mention mode) (suggestions/set-search-text db editor-id "") db))))

(flow/reg-event ::open open)

(defn close
  "The menu goes, and its suggestions with it."
  [db & _]
  (if-let [{:keys [editor-id mode]} (::open db)]
    (cond-> (dissoc db ::open) (= :mention mode) (suggestions/clear-results editor-id))
    db))

(flow/reg-event ::close close)

(defn refresh
  "The text or the caret moved: the menu goes when the caret left it, else it
  asks for what the new query names."
  [db & _]
  (if-let [{:keys [editor-id mode] :as o} (::open db)]
    (if-let [q (query db o)]
      (if (and (= :emoji mode)
               (or (re-find #"\s" q)
                   ;; Nothing is named so (once the emoji are loaded).
                   (and (seq q) (= :success (flow/sub db :common.reactions.state.emoji/load-state)) (empty? (results db)))))
        (close db)
      (cond-> (update-in db [::open :selected] #(min (or % 0) (max 0 (dec (count (results db))))))
        (and (= :mention mode) (not= q (flow/sub db ::suggestions/search-text editor-id)))
        (suggestions/set-search-text editor-id q)))
      (close db))
    db))

(defn move
  "The selected row moves `delta` rows."
  [db delta]
  (if-let [{:keys [selected]} (::open db)]
    (let [n (count (results db))]
      (if (pos? n) (assoc-in db [::open :selected] (mod (+ (or selected 0) delta) n)) db))
    db))

(flow/reg-event ::move move)

(defonce ^{:doc "Whether the mention hint was shown already (kept in the browser)."}
  hint-seen
  (atom (try (some? (.getItem js/localStorage "boards.mention-hint-seen")) (catch :default _ false))))

(defn- hint-seen? [] @hint-seen)

(defn- hint-seen! []
  (reset! hint-seen true)
  (try (.setItem js/localStorage "boards.mention-hint-seen" "1") (catch :default _ nil)))

(flow/reg-sub ::hint (fn [db _] (::hint db)))

(defn dismiss-hint
  "Closes the one-time hint of the first mention of a person."
  [db]
  (dissoc db ::hint))

(flow/reg-event ::dismiss-hint dismiss-hint)

(defn choose
  "Puts the selected result (or result `index`) in the text in place of the
  trigger and what was typed after it: a mention, or an emoji."
  [db & [index]]
  (if-let [{:keys [vk editor-id block-id start selected] :as open} (::open db)]
    (let [q (query db open)
          rs (results db)
          r (nth rs (or index selected 0) nil)
          o (input/object db vk editor-id)]
      (if (and r o q)
        (let [caret (+ start (count (:trigger open)) (count q))
              marks (vec (input/marks-for db o [block-id start]))
              o' (-> o
                     (input/delete-between [block-id start] [block-id caret])
                     (input/insert-at [block-id start]
                                      (if (:native r) (:native r) (str (:text r) " "))
                                      marks))
              ;; The mention's text is marked, the space after it is not.
              o' (if (:native r)
                   o'
                   (update-in o' [:data :content block-id :content]
                              nodes/set-mark start (+ start (count (:text r))) [:ref (:attrs r)] true))
              end (+ start (count (or (:native r) (str (:text r) " "))))]
          (-> (input/save-object (input/before-edit db o nil) vk o')
              (dissoc ::open)
              (as-> db (if (= :mention (:mode open)) (suggestions/clear-results db editor-id) db))
              ;; The first person mentioned in a doc: "Mentioned people are not notified".
              (as-> db (if (and (:user-id (:attrs r)) (not (hint-seen?)))
                         (do (hint-seen!) (assoc db ::hint {:block-id block-id :start start}))
                         db))
              (assoc ::input/caret [block-id end])))
        (close db)))
    db))

(flow/reg-event ::choose choose)

(defn type-trigger
  "Types `trigger` (@) at the selection from `anchor` to `focus`, which opens the
  menu on it (after a space, when the text before isn't one). The Mention
  button and the slash menu's Workspace link do this. Original: gZd."
  [db vk object-id trigger anchor focus]
  (let [o (input/object db vk object-id)
        [start _] (input/ordered o anchor focus)
        [id off] start
        before (subs (nodes/text (input/block-content o id)) 0 off)
        text (if (or (str/blank? before) (re-find #"\s$" before)) trigger (str " " trigger))]
    (input/insert-replacement-text! db vk object-id anchor focus text)))

(flow/reg-event ::type-trigger type-trigger)
