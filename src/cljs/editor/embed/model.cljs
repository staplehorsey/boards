(ns editor.embed.model
  "What a doc's embed block can show for a web address or embed code: a
  player or page of a known provider in a frame, or, for any other address, a
  link card. Original: editor.embed.model (the provider table and
  fixed-aspect-ratio)."
  (:require [clojure.string :as str]))

(defn- encode [s] (js/encodeURIComponent s))

(defn- url-parts
  "{:host :path :query} of `url`, nil when it is not a web address."
  [url]
  (try
    (let [u (js/URL. url)]
      (when (#{"http:" "https:"} (.-protocol u))
        {:host (str/replace (.-hostname u) #"^www\." "")
         :path (.-pathname u)
         :params (.-searchParams u)}))
    (catch :default _ nil)))

(defn iframe-src
  "The address of the iframe in an embed code `text` (<iframe … src=\"…\">), or nil."
  [text]
  (second (re-find #"(?i)<iframe[^>]*\ssrc=[\"']([^\"']+)[\"']" (or text ""))))

(defn address
  "The web address `text` is: the address in it, or the src of the iframe of the
  embed code it is."
  [text]
  (let [t (str/trim (or text ""))]
    (or (iframe-src t)
        (when (and (not (re-find #"\s" t)) (re-find #"^[^/:@]+\.[a-zA-Z]{2,}(/.*)?$|^https?://" t))
          (if (re-find #"^[a-zA-Z][a-zA-Z0-9+.-]*:" t) t (str "https://" t))))))

(defn frame
  "How the address `url` shows in a frame: {:src :aspect-ratio} (or :height), or
  nil when it has no player of its own."
  [url]
  (when-let [{:keys [host path params]} (url-parts url)]
    (let [segs (vec (remove str/blank? (str/split path #"/")))
          youtube (fn [id] (when (seq id) {:src (str "https://www.youtube.com/embed/" id) :aspect-ratio (/ 16 9)}))]
      (cond
        (= "youtu.be" host) (youtube (first segs))
        (#{"youtube.com" "m.youtube.com" "music.youtube.com"} host)
        (cond
          (= "watch" (first segs)) (youtube (.get params "v"))
          (#{"embed" "shorts" "live"} (first segs)) (youtube (second segs)))
        (= "vimeo.com" host)
        (when-let [id (some #(when (re-matches #"\d+" %) %) segs)]
          {:src (str "https://player.vimeo.com/video/" id) :aspect-ratio (/ 16 9)})
        (= "player.vimeo.com" host) {:src url :aspect-ratio (/ 16 9)}
        (= "loom.com" host)
        (when (#{"share" "embed"} (first segs)) {:src (str "https://www.loom.com/embed/" (second segs)) :aspect-ratio (/ 16 9)})
        (= "open.spotify.com" host)
        (when (and (>= (count segs) 2) (#{"track" "album" "playlist" "episode" "show" "artist"} (first segs)))
          {:src (str "https://open.spotify.com/embed/" (first segs) "/" (second segs)) :height 152})
        (= "figma.com" host)
        (when (#{"file" "design" "proto" "board"} (first segs))
          {:src (str "https://www.figma.com/embed?embed_host=boards&url=" (encode url)) :aspect-ratio (/ 4 3)})
        (= "docs.google.com" host)
        (when (#{"document" "spreadsheets" "presentation"} (first segs))
          {:src (str/replace url #"/(edit|view)[^/]*$" "/preview") :aspect-ratio (/ 4 3)})
        :else nil))))

(defn host-of
  "The host of `url` for a link card."
  [url]
  (:host (url-parts url)))
