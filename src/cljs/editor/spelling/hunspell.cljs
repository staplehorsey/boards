(ns editor.spelling.hunspell
  "Checking words against a hunspell dictionary (an .aff file of affix rules
  and .dic files of words with affix flags). This is the original's own
  module: hunspell built to wasm with its loader (src/recovered/hunspell.js,
  made loadable by tools/extract-hunspell.mjs into public/s/hunspell.js),
  which mounts the pack's files, makes a checker from the affix and
  dictionary file and adds the extra word lists. Original: UZd, PZd and QZd
  (main.js:231780-231905)."
  (:require [clojure.string :as str]))

(defonce ^:private module-promise (atom nil))

(defn- load-script! [url]
  (js/Promise. (fn [resolve reject]
                 (let [script (.createElement js/document "script")]
                   (set! (.-src script) url)
                   (set! (.-onload script) resolve)
                   (set! (.-onerror script) #(reject (js/Error. (str "Unable to load " url))))
                   (.appendChild (.-head js/document) script)))))

(defn load-module!
  "A promise of the initialized hunspell wasm module. Original: lHd of the
  hunspell module, then its loadModule."
  []
  (or @module-promise
      (reset! module-promise
              (-> (if (exists? js/document)
                    (load-script! "/s/hunspell.js")
                    (do (when-not (exists? js/self) (set! (.-self js/globalThis) js/globalThis))
                        (js/require (str (.cwd js/process) "/public/s/hunspell.js"))
                        (js/Promise.resolve)))
                  (.then #(.loadModule ^js (.-boardsHunspell js/globalThis)))))))

(defn make
  "A dictionary from the bytes (Uint8Arrays) of an affix file, a dictionary
  file and any extra word lists, on module `module`. Original: UZd (create,
  then addDictionary of each extra list)."
  [^js module aff dic extras]
  (let [checker (.create module (.mountBuffer module aff (str (random-uuid) ".aff"))
                         (.mountBuffer module dic (str (random-uuid) ".dic")))]
    (doseq [extra extras]
      (.addDictionary checker (.mountBuffer module extra (str (random-uuid) ".dic"))))
    {:checker checker}))

(defn spell?
  "Whether the dictionary knows `word`. Original: H5c."
  [{:keys [^js checker]} word]
  (try (boolean (.spell checker word))
       (catch :default e
         (js/console.error "Spellcheck WASM error" e)
         false)))

(defn suggest
  "The dictionary's suggestions for the misspelled `word`."
  [{:keys [^js checker]} word]
  (try (vec (.suggest checker word))
       (catch :default _ [])))

(defn- user-word [word]
  (-> word (str/replace #"[‘’]" "'") (str/replace #"[“”]" "\"")))

(defn add-word!
  "Teaches the dictionary a word of the user's. Original: SZd (addWord)."
  [{:keys [^js checker]} word]
  (.addWord checker (user-word word)))

(defn remove-word!
  "Makes the dictionary forget a word of the user's. Original: SZd (removeWord)."
  [{:keys [^js checker]} word]
  (.removeWord checker (user-word word)))
