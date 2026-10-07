(ns editor.spelling.state
  "Spellchecking of an editor's blocks: the words of each block that the
  dictionary of the user's language doesn't know are its mistakes, which the
  editor underlines. Original: editor.spelling.state (main.js:232064,
  455811-455842) and app.spellcheck (the dictionary of the language, loaded
  once an editor opens: main.js:231780-231905). A frame's name is checked as
  its one paragraph."
  (:require [board.text.layout :as layout]
            [clojure.string :as str]
            [editor.core.model.frame :as frame]
            [editor.core.model.nodes :as nodes]
            [editor.spelling.hunspell :as hunspell]
            [editor.plugin.hooks :as hooks]
            [editor.spelling.model]
            [editor.spelling.packs :as packs]
            [items.state :as items]
            [page.state :as page]
            [uni.flow :as flow]))

(defn- language-code
  "The pack code for browser language `lang` (en-us: en), if there is one.
  Original: DZd (with AZd, which upper-cases the region)."
  [lang]
  (let [lang (str/replace lang #"-(.+)$" (fn [[_ region]] (str "-" (str/upper-case region))))
        base (re-find #"^[a-z]+" lang)]
    (some #(when (contains? packs/packs %) %) [lang base])))

(defn- stored [k]
  (try (.getItem js/localStorage k) (catch :default _ nil)))

(defn- store! [k v]
  (try (.setItem js/localStorage k v) (catch :default _ nil)))

(defonce ^{:doc "The language the user chose to check in, or nil for the browser's. Original: the
  languages setting (a_d)."}
  language-setting
  (atom (stored "boards.spelling.language")))

(defonce ^{:doc "Whether blocks are spellchecked at all (the Check spelling setting, on by default).
  Original: the check-spelling setting (tSd)."}
  check-spelling-setting
  (atom (not= "false" (stored "boards.spelling.enabled"))))

(defonce ^{:doc "The words the user added to the dictionary. Original: user-dictionary (U5j)."}
  user-words
  (atom (try (set (js->clj (js/JSON.parse (or (stored "boards.spelling.words") "[]")))) (catch :default _ #{}))))

(defn check-spelling?
  "Whether blocks are spellchecked."
  []
  @check-spelling-setting)

(defn current-language
  "The language blocks are checked in: the one chosen in the settings, else
  the browser's first with a pack, else English. Original: a_d (the
  languages setting, or the browser's) and VZd (the first)."
  []
  (or (when (contains? packs/packs @language-setting) @language-setting)
      (first (keep language-code (conj (vec (some-> js/navigator .-languages)) "en")))))

(defonce ^{:doc "Language code -> {:status :loading|:ready|:failed|:unsupported :dict}."}
  dictionaries
  (atom {}))

(defn- fetch-bytes [url]
  (-> (js/fetch url)
      (.then (fn [^js response]
               (if (.-ok response) (.arrayBuffer response) (throw (js/Error. (.-statusText response))))))
      (.then #(js/Uint8Array. %))))

(defn- load-dictionary!
  "Loads the hunspell module and the pack of language `code`, makes its
  dictionary; then `on-ready` runs. Original: UZd (the language pack mounted
  into hunspell)."
  [code on-ready]
  (let [{:keys [aff dic extra]} (get packs/packs code)]
    (swap! dictionaries assoc code {:status :loading})
    (-> (js/Promise.all (clj->js (into [(hunspell/load-module!)] (map fetch-bytes) (concat [aff dic] extra))))
        (.then (fn [loaded]
                 (let [[module aff-bytes dic-bytes & extras] (array-seq loaded)]
                   (let [dict (hunspell/make module aff-bytes dic-bytes extras)]
                     (doseq [w @user-words] (hunspell/add-word! dict w))
                     (swap! dictionaries assoc code {:status :ready :dict dict}))
                   (on-ready))))
        (.catch (fn [e]
                  (swap! dictionaries assoc code {:status :failed})
                  (js/console.error "Unable to initialize spell checker: " e))))))

(declare mark-all-blocks-dirty)

(defn- dictionary-ready!
  "Every open editor's blocks are checked again once the dictionary is there
  (this is not an event: the original's dictionary is not in its db)."
  []
  (let [ids (keys (::root @flow/app-db))]
    (swap! flow/app-db #(reduce mark-all-blocks-dirty % ids))
    (doseq [id ids] (flow/dispatch ::spellcheck-dirty-blocks id))))

(defn- dictionary
  "The dictionary of the current language once it is loaded; its loading
  starts with the first call."
  []
  (let [code (current-language)
        {:keys [status dict]} (get @dictionaries code)]
    (case status
      :ready dict
      (nil) (do (load-dictionary! code dictionary-ready!) nil)
      nil)))

(flow/reg-sub ::mistakes
              ;; The checked blocks of editor `editor-id`: {block-id {:text :mistakes}}.
              (fn [db editor-id] (get-in db [::root editor-id :blocks])))

(defn mark-all-blocks-dirty
  "Original: F_d (it then queues spellcheck-dirty-blocks with dispatch-next,
  which the original doesn't trace)."
  [db editor-id]
  (assoc-in db [::root editor-id :all-dirty?] true))

(flow/reg-event ::mark-all-blocks-dirty mark-all-blocks-dirty)

(def ^:private word-source
  "A word: letters, marks and digits, with apostrophes, hyphens and
  connector punctuation inside. Original: K5c."
  "(?:(?![\\uFE0E\\uFE0F])[\\p{L}\\p{M}\\p{Nd}])+(?:[\\p{Pc}'’-](?:(?![\\uFE0E\\uFE0F])[\\p{L}\\p{M}\\p{Nd}])+)*")

(def ^:private email-source
  "Original: I5c."
  "[a-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\\.[a-z0-9!#$%&'*+/=?^_`{|}~-]+)*@[a-z0-9-]+(?:\\.[a-z0-9-]+)+")

(def ^:private url-source
  "Original: J5c."
  "https?://[-\\w/.~:\\\\/?#\\[\\]@!$&'()*+,;=%]+")

(defn- matches
  "[start end text] of the matches of `source` in `text`. Original: gEa."
  [source flags text]
  (let [re (js/RegExp. source (str "g" flags))]
    (loop [out []]
      (if-let [m (.exec re text)]
        (let [s (aget m 0)]
          (when (empty? s) (set! (.-lastIndex re) (inc (.-lastIndex re))))
          (recur (conj out [(.-index m) (+ (.-index m) (count s)) s])))
        out))))

(defn- code-ranges
  "[start end] of the text of `block` that is code, which isn't checked
  (spellcheck-tag? is false for :code)."
  [block]
  (second (reduce (fn [[pos out] {:keys [text] :as leaf}]
                    (let [end (+ pos (count text))]
                      [end (cond-> out (nodes/has-mark? leaf :code) (conj [pos end]))]))
                  [0 []] (nodes/leaves (:content block)))))

(defn- block-mistakes
  "The words of `block` (its `text`) that `dict` doesn't know, other than
  those in links, e-mail addresses and code, numbers, and words in capitals.
  Original: L5c."
  [dict block text]
  ;; A code block is not checked (spellcheck-tag? is false for it).
  (let [excluded (concat (map (juxt first second) (matches email-source "i" text))
                         (map (juxt first second) (matches url-source "" text))
                         (code-ranges block))]
    (vec (for [[start end word] (matches word-source "u" text)
               :when (and (not= :code-block (:tag block))
                          (> (count word) 1)
                          (not (re-find #"\d" word))
                          (not (re-matches #"[A-Z]+(?:'?s)?" word))
                          (not (hunspell/spell? dict word))
                          (not (some (fn [[from to]] (and (<= from end) (>= to start))) excluded)))]
           {:start start :end end :text word}))))

(def ^:private slice-ms
  "How long one event checks blocks before the rest wait for the next one.
  Original: M_d (more than 3 ms)."
  3)

(defn spellcheck-dirty-blocks
  "Checks the blocks of editor `editor-id` that changed since they were last
  checked (all of them when marked dirty). A check that takes more than
  `slice-ms` leaves the blocks it hasn't reached to the next event (:todo).
  Original: M_d."
  [db editor-id & _]
  (let [object (when (contains? (::root db) editor-id) (some-> (or (page/editable db editor-id) (items/get-item db editor-id)) frame/editable))
        content (get-in object [:data :content])]
    (if-not (map? content)
      (update db ::root dissoc editor-id)
      (if-not (check-spelling?)
        (assoc-in db [::root editor-id] {:blocks {}})
        (if-let [dict (dictionary)]
        (let [{:keys [all-dirty? blocks todo]} (get-in db [::root editor-id])
              started (js/performance.now)
              pending (if all-dirty?
                        (set (keys content))
                        (into (or todo #{})
                              (for [[id block] content
                                    :when (or (not= (layout/block-text block) (:text (get blocks id)))
                                              (not= (:tag block) (:tag (get blocks id))))]
                                id)))]
          (loop [ids (filter pending (keys content))
                 blocks (select-keys blocks (keys content))]
            (if-let [[id & more] (seq ids)]
              (let [block (get content id)
                    text (layout/block-text block)
                    blocks (assoc blocks id {:text text :tag (:tag block) :mistakes (block-mistakes dict block text)})]
                (if (and (seq more) (> (- (js/performance.now) started) slice-ms))
                  (-> (assoc-in db [::root editor-id] {:blocks blocks :todo (set more)})
                      (flow/dispatch-next ::spellcheck-dirty-blocks editor-id))
                  (recur more blocks)))
              (assoc-in db [::root editor-id] {:blocks blocks}))))
        (assoc-in db [::root editor-id :all-dirty?] true))))))

(flow/reg-event ::spellcheck-dirty-blocks spellcheck-dirty-blocks)

(defn open
  "Editor `editor-id` starts: its blocks are checked from now on."
  [db editor-id]
  (update-in db [::root editor-id] #(or % {})))

(defn teardown
  "Forgets editor `editor-id`'s mistakes (editing ends)."
  [db editor-id]
  (update db ::root dissoc editor-id))

(defmethod hooks/on-content-changed-hook :editor.spelling.model/plugin
  ;; The changed blocks are checked once typing pauses. Original: T6c's
  ;; method (it marks the changed blocks dirty and checks them).
  [db _plugin editor-id & _]
  (flow/dispatch-debounced db 100 ::spellcheck-dirty-blocks editor-id))

(defn suggestions
  "The dictionary's suggestions for the misspelled `word`, if it is loaded."
  [word]
  (when-let [dict (:dict (get @dictionaries (current-language)))]
    (hunspell/suggest dict word)))

(defn- recheck-all
  "Every open editor's blocks are checked again."
  [db]
  (let [ids (keys (::root db))]
    (reduce (fn [db id] (-> (mark-all-blocks-dirty db id) (flow/dispatch-next ::spellcheck-dirty-blocks id))) db ids)))

(defn add-user-word
  "Adds `word` to the user's dictionary: it isn't a mistake from now on.
  Original: add-user-word (h0d)."
  [db _editor-id word]
  (swap! user-words conj word)
  (store! "boards.spelling.words" (js/JSON.stringify (clj->js (vec @user-words))))
  (doseq [{:keys [dict]} (vals @dictionaries)]
    (when dict (hunspell/add-word! dict word)))
  (recheck-all db))

(flow/reg-event ::add-user-word add-user-word)

(defn parse-words
  "The words of `text`, separated by spaces, commas or lines."
  [text]
  (into #{} (remove str/blank?) (str/split (or text "") #"[\s,]+")))

(defn set-user-words
  "Makes `text`'s words the user's dictionary. Words taken out make the loaded
  dictionaries load again, as hunspell can't forget one."
  [db text]
  (let [words (parse-words text)
        removed? (seq (remove words @user-words))]
    (reset! user-words words)
    (store! "boards.spelling.words" (js/JSON.stringify (clj->js (vec words))))
    (if removed?
      (reset! dictionaries {})
      (doseq [{:keys [dict]} (vals @dictionaries)]
        (when dict (doseq [w words] (hunspell/add-word! dict w)))))
    (recheck-all db)))

(flow/reg-event ::set-user-words set-user-words)

(defn set-language
  "Checks in the language with pack `code` from now on. Original: set-language
  (r5j)."
  [db code]
  (reset! language-setting code)
  (store! "boards.spelling.language" code)
  (recheck-all db))

(flow/reg-event ::set-language set-language)

(flow/reg-sub ::check-spelling?
              ;; Whether blocks are spellchecked (the setting; it is in the db once changed).
              (fn [db _] (get db ::check-spelling? (check-spelling?))))

(defn set-check-spelling
  "Spellchecks blocks, or stops. Original: A_d (the check-spelling setting)."
  [db on?]
  (reset! check-spelling-setting (boolean on?))
  (store! "boards.spelling.enabled" (str (boolean on?)))
  (recheck-all (assoc db ::check-spelling? (boolean on?))))

(flow/reg-event ::set-check-spelling set-check-spelling)
