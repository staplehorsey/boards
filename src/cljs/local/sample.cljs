(ns local.sample
  "The sample board: one board with an example of every kind of object,
  shipped with the app as an ordinary `.boards` file
  (public/s/samples/sample.boards, made by tools/make-sample.mjs). Opening
  it imports that file the way a person imports any other, so every open
  makes a fresh copy under My boards and shows it."
  (:require [app.api :as api]
            [local.portability :as portability]))

(def url "/s/samples/sample.boards")

(defn available?
  "Whether the sample can be opened here: in the local library (browser and
  desktop app), where imports are stored."
  []
  (not (api/server-mode?)))

(defn open!
  "Imports the sample board into My boards and opens it. Returns a promise."
  []
  (-> (js/fetch url)
      (.then (fn [^js res]
               (if (.-ok res)
                 (.arrayBuffer res)
                 (throw (js/Error. (str "the app is missing its sample (" (.-status res) ")"))))))
      (.then #(portability/import-bytes! (js/Uint8Array. %)))
      (.catch (fn [error]
                (js/console.error error)
                (portability/notify! (str "Could not open the sample board: " (.-message error)))))))
