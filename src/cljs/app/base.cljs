(ns app.base
  "Where the app is served: the root of its origin (\"\", the default and
  every server), or a sub-path such as \"/boards\" for the standalone web
  edition (`npm run dist:web -- --base /boards`, which also rewrites the
  static files' paths). Routes are prefixed with it and URLs stripped of it."
  (:require [clojure.string :as str]))

(goog-define path "")

(defn prefix
  "Path `p` (starting with /) under the app's base."
  [p]
  (if (seq path) (str path p) p))

(defn strip
  "URL path `url` without the app's base (\"/\" for the base itself)."
  [url]
  (if (and (seq path) (string? url) (or (= url path) (str/starts-with? url (str path "/")) (str/starts-with? url (str path "?"))))
    (let [rest (subs url (count path))]
      (if (or (str/blank? rest) (str/starts-with? rest "?")) (str "/" rest) rest))
    url))
