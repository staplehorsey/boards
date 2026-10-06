(ns board.link.embed
  "Embeds: the addresses of pages that can be shown inside the app (a video to
  play on its card). `parse` tells which provider an address is of and which
  page of it; `iframe-url` is where its player is, `original-url` where the
  page itself is. Original: embed.model (parse-url Lw, iframe-url qZe,
  original-url bP, video? VEc; main.js:429600-429860) and board.link.model's
  video-embed-size (sZe, main.js:443628).
  The original knows YouTube, Vimeo, Loom, Figma, Airtable, Canva, Hex and
  CodePen (and its own boards); a link on a board plays only the videos of the
  first three (VEc). The others have their iframe address here too, for what
  shows pages of those."
  (:require [clojure.string :as str]))

(def providers
  "The providers, in the original's order: [type name]. Original: Pvb."
  [[:figma "Figma"] [:airtable "Airtable"] [:loom "Loom"] [:youtube "YouTube"] [:vimeo "Vimeo"]
   [:canva "Canva"] [:hex "Hex"] [:codepen "CodePen"]])

(defn provider-name [type] (some (fn [[t n]] (when (= t type) n)) providers))

(defn- parse-url [url]
  (try (js/URL. (str/trim (str url))) (catch :default _ nil)))

(defn- host-key
  "The last two labels of a host: \"www.youtube.com\" -> \"youtube.com\". Original: Lw's dispatch."
  [^js u]
  (let [labels (str/split (.-hostname u) #"\.")]
    (str/join "." (take-last 2 labels))))

(defn- query
  "The query of `u` as a map of strings."
  [^js u]
  (into {} (map (fn [[k v]] [k v])) (es6-iterator-seq (.entries (.-searchParams u)))))

(defn- fragment [^js u] (some-> (.-hash u) not-empty (subs 1)))

(defn- seconds
  "Seconds of \"1h2m3s\", \"90s\" or \"90\". Original: Xvb."
  [s]
  (when-let [[_ h m sec] (some->> s (re-matches #"(?:(\d+)h)?(?:(\d+)m)?(\d+)?s?"))]
    (let [n #(if % (js/parseInt % 10) 0)]
      (when (or h m sec) (+ (* 3600 (n h)) (* 60 (n m)) (n sec))))))

(defn- encode-query
  "`{k v}` as \"k=v&…\" (nil for an empty map). Original: MWa."
  [m]
  (when (seq m)
    (str/join "&" (map (fn [[k v]] (str (js/encodeURIComponent (name k)) "=" (js/encodeURIComponent (str v)))) m))))

(defmulti parse*
  "The embed an address is of, by its host's last two labels, or nil."
  (fn [host-key _u] host-key))
(defmethod parse* :default [_ _] nil)

(defn- youtube
  "Original: cwb."
  [^js u nocookie?]
  (let [path (.-pathname u)
        q (query u)
        id (cond (str/includes? path "/embed/") (nth (str/split path #"/") 2 nil)
                 (= "/watch" path) (get q "v")
                 (= "youtu.be" (.-hostname u)) (nth (str/split path #"/") 1 nil)
                 :else nil)]
    (when (not-empty id)
      (let [start (or (get q "start") (get q "t") (some->> (fragment u) (re-find #"t=([^&]+)") second))]
        {:type :youtube :id id :start (seconds start) :nocookie? (boolean nocookie?)
         :controls-off? (= "0" (get q "controls"))}))))

(defmethod parse* "youtube.com" [_ u] (youtube u false))
(defmethod parse* "youtu.be" [_ u] (youtube u false))
(defmethod parse* "youtube-nocookie.com" [_ u] (youtube u true))

(defmethod parse* "loom.com" [_ u]
  (when-let [[_ id] (re-find #"/(?:embed|share)/([0-9a-f]{32})" (.-pathname u))]
    {:type :loom :id id :start (get (query u) "t")}))

(defmethod parse* "vimeo.com" [_ u]
  (when-let [[_ id hash] (re-matches #"(?:/video|/album/[0-9a-z]+?/video|/showcase/[0-9a-z]+?/video|/channels/[0-9a-z]+?|/ondemand/[0-9a-z]+?|/groups/[0-9a-z]+?/videos)?/(\d+)/*([0-9a-z]+)*"
                                      (.-pathname u))]
    {:type :vimeo :id id
     :start (some->> (fragment u) (re-find #"t=(\d+)s") second js/parseInt)
     :params (cond-> (dissoc (query u) "autoplay") hash (assoc "h" hash))}))

(defmethod parse* "figma.com" [_ u]
  (let [url (if (= "/embed" (.-pathname u))
              (get (query u) "url")
              (when (re-find #"/(?:[\w-]+)/(?:[0-9a-zA-Z]{22,128})(?:/.*)?" (.-pathname u)) (str u)))]
    (when url {:type :figma :url url})))

(defmethod parse* "airtable.com" [_ u]
  (when-let [[_ id] (re-find #"(?:/embed)?/((?:app.+|)shr.+)" (.-pathname u))]
    {:type :airtable :id id :params (query u)}))

(defmethod parse* "canva.com" [_ u]
  (when-let [[_ id a b] (re-find #"/design/([^/]+)(?:/([^/]+))?(?:/([^/]+))?" (.-pathname u))]
    (if b
      {:type :canva :id id :token a :view b}
      {:type :canva :id id :view (when (#{"watch" "edit" "view"} a) a) :token (when-not (#{"watch" "edit" "view"} a) a)})))

(defmethod parse* "hex.tech" [_ u]
  (let [[_ org kind project] (str/split (.-pathname u) #"/")
        q (query u)]
    (when (and (= "app" kind) (not (str/blank? org)) (not (str/blank? project)))
      {:type :hex :org org :project project :cell (or (get q "selectedStaticCellId") (get q "embeddedStaticCellId"))})))

(defmethod parse* "codepen.io" [_ u]
  (when-let [[_ user kind id] (re-find #"/([^/]+)/(pen|details|full)/([^/]+)" (.-pathname u))]
    {:type :codepen :id id :kind kind :user user}))

(defn parse
  "The embed (a map with its :type) the address `url` is, or nil."
  [url]
  (when-let [u (parse-url url)]
    (when (contains? #{"http:" "https:"} (.-protocol u))
      (parse* (host-key u) u))))

(defmulti iframe-url
  "Where the player of embed `e` is. Original: qZe."
  :type)
(defmethod iframe-url :default [_] nil)

(defmethod iframe-url :youtube [{:keys [id start nocookie? controls-off?]}]
  (let [q (cond-> {}
            start (assoc "start" start)
            controls-off? (assoc "controls" "0"))
        base (str "https://www.youtube" (when nocookie? "-nocookie") ".com/embed/" id)]
    (if-let [qs (encode-query q)] (str base "?" qs) base)))

(defmethod iframe-url :loom [{:keys [id start]}]
  (str "https://www.loom.com/embed/" id (when start (str "?t=" start))))

(defmethod iframe-url :vimeo [{:keys [id start params]}]
  (let [base (str "https://player.vimeo.com/video/" id)
        base (if-let [qs (encode-query params)] (str base "?" qs) base)]
    (if start (str base "#t=" start "s") base)))

(defmethod iframe-url :figma [{:keys [url]}]
  (str "https://www.figma.com/embed?" (encode-query {"embed_host" "boards" "url" url})))

(defmethod iframe-url :airtable [{:keys [id params]}]
  (let [base (str "https://airtable.com/embed/" id)]
    (if-let [qs (encode-query params)] (str base "?" qs) base)))

(defmethod iframe-url :canva [{:keys [id token]}]
  (str "https://www.canva.com/design/" id (when token (str "/" token)) "/view?embed&meta"))

(defmethod iframe-url :hex [{:keys [org project cell]}]
  (str "https://app.hex.tech/" org "/app/" project "/latest?embedded=true"
       (when cell (str "&embeddedStaticCellId=" (js/encodeURIComponent cell)))))

(defmethod iframe-url :codepen [{:keys [user id]}]
  (str "https://codepen.io/" user "/embed/" id "?default-tab=result-box"))

(defmulti original-url
  "Where the page of embed `e` is. Original: bP."
  :type)
(defmethod original-url :default [e] (iframe-url e))

(defmethod original-url :youtube [{:keys [id start]}]
  (str "https://www.youtube.com/watch?" (encode-query (cond-> {"v" id} start (assoc "start" start)))))

(defmethod original-url :loom [{:keys [id start]}]
  (str "https://www.loom.com/share/" id (when start (str "?t=" start))))

(defmethod original-url :vimeo [{:keys [id start]}]
  (str "https://vimeo.com/" id (when start (str "#t=" start "s"))))

(defmethod original-url :figma [{:keys [url]}] url)

(defmethod original-url :airtable [{:keys [id]}] (str "https://airtable.com/" id))

(defmethod original-url :canva [{:keys [id token view]}]
  (str "https://www.canva.com/design/" id (when token (str "/" token)) (when view (str "/" view))))

(defmethod original-url :hex [{:keys [org project cell]}]
  (str "https://app.hex.tech/" org "/app/" project "/latest" (when cell (str "?selectedStaticCellId=" (js/encodeURIComponent cell)))))

(defmethod original-url :codepen [{:keys [user kind id]}]
  (str "https://codepen.io/" user "/" kind "/" id))

(defmulti video?
  "Whether embeds of `type` are videos, which play on their link's card. Original: VEc."
  identity)
(defmethod video? :default [_] false)
(doseq [t [:youtube :vimeo :loom]] (defmethod video? t [_] true))

(defmulti video-size
  "The size a video of `type` plays at. Original: sZe."
  identity)
(defmethod video-size :default [_] nil)
(defmethod video-size :vimeo [_] {:width 640 :height 360})
(defmethod video-size :loom [_] {:width 560 :height 315})
(defmethod video-size :youtube [_] {:width 560 :height 315})

(def allowed-player-prefixes
  "The addresses a link's player may be loaded from. Original: EXg."
  ["//www.youtube.com/embed/" "//www.loom.com/embed/" "//player.vimeo.com/video/"])

(defn playable-url?
  "Whether `play-url` (a link's :play-url, without its scheme's colon) is one of the players."
  [play-url]
  (boolean (and (string? play-url) (some #(str/starts-with? play-url %) allowed-player-prefixes))))

(defn video-embed
  "For `url`: the video it is of, {:type :play-url :size :original-url :name}, or nil
  when it isn't a video of a known provider. Original: tZe's WEc/VEc branch."
  [url]
  (when-let [e (parse url)]
    (when (video? (:type e))
      {:type (:type e)
       :name (provider-name (:type e))
       ;; Without the scheme, as the original keeps it (qZe with /^https?:/ removed).
       :play-url (str/replace (iframe-url e) #"^https?:" "")
       :size (video-size (:type e))
       :original-url (original-url e)})))
