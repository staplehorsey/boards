(ns board.clipboard.apps.figma.prepare
  "What the normalized nodes of a FigJam paste (board.clipboard.apps.figma.model) are given before objects
  are made of them: the icons of the components that are shapes (a database, a server rack, ... and the
  cloud providers' icons from the symbols they are made of), the stamps (an emoji, a thumb up, ...), and
  the mind maps (the text nodes of a tree, each knowing its level, its side and the node above it).
  Each entry ({:id :parent :rect :angle :world :parent-world :source}) gets what it needs: :icon-name,
  :icon-deco, :stamp-style or :mindmap, and its source what colors and text an icon has
  (:figma/body, :figma/text).
  Original: lDf, aDf, $Cf, ZCf, XCf, FDf, IDf and BDf (main.js:258997-259372, 259123-259196, 469646-469647)."
  (:require [board.clipboard.apps.figma.kiwi :as kiwi]
            [board.clipboard.apps.figma.model :as model]
            [clojure.string :as str]))

;; ---------------------------------------------------------------------------
;; Components that are shapes

(def ^:private component-icons
  "The icon each of FigJam's shape components (by their key) is. Original: fDf."
  (zipmap (str/split "95c26c3628e24065ad6abde524e7cbeb9825d466 432107f31e99abe8d9855e9f34bee95d20dd57c1 c126e7e9ea71e6e75a5713f37fa28fb7252d7fbe b3abe69f2adf828533836dc0e44328a9f74c706c 8e78fdbc59a0c111c121a4273c81e0f5cc209942 3be73f96b2958ee46f3c94fbbd97bd4b54953746 6bf11b0f16a78ae4efbe09dd722019ce8b31b54c 4a9231aff7c7e900705575a4381d583c40044034 e2cdd3f217277d527ba923d8c793ac3127510a38 b10ed12837fd9823a2225fd31545d9ee6570011f 881738245e3d3f1415377fedd31b79188475a4aa b2dfdd2e8e37d5b5b47129a5bf7585f5276d1640 5ce69e71c8b11da1ea15262f0209705eb0246315 1b1dd47aed1f891a6cde0fbf6a258fd3b596b3fd 28e53cf2c09d8556ca796cbfc7678a5648d50b8f e0f5969321471d05c663118008337ec104d2a195 4dc8eca6f761fd5f0f4826e82da54c6b33a90e1f 658a91edd6131ed5f70b9dc0fb5451f597e411ac cb25def9efd51b70ace34b16ea54cefd633c6de8 d5c1218fccbe5faaf6e047a937c68dca578e57da 5b50f2e07f0c7609d538d7d853f0ff38088a5bc4 ec2f297a07363be5a5f619d800a99785910e87a5 a7d8291696960154791baf532756c9f08abe2cc7 0d0b97a7a4a46472de845b5e2ab4dceeb4e0b934 654154c8b304e389ba0501d9866e8b907e631cd4 3ba00a4c476d3ce2d0b19d32b0e21cbed9e5e5b0" #" ")
          (str/split "box mail cloud-25 single-01 app file-text server-rack wallet-90 send-message shield cpu pin-3 database round-dollar mobile-button js-console desktop disk-reader pulse-chart world-2 chat box-3d-50 window-dev lightning key-26 settings-gear-65" #" ")))

(def ^:private aliases
  "The icons the cloud providers' that are named alike are. Original: YCf."
  {"amazon-elastic-file-system" "amazon-efs"
   "amazon-msk" "amazon-managed-streaming-for-apache-kafka"
   "aws-data-exchange-for-apis" "aws-data-exchange"
   "aws-directory-bucket" "amazon-simple-storage-service"
   "aws-s3-express-one-zone" "amazon-simple-storage-service"
   "aws-s3-tables" "amazon-simple-storage-service"})

(defn- aws-name
  "The name of an AWS icon, as the library names them, from what a symbol is called. Original: ZCf."
  [s]
  (let [a (str/replace (str/lower-case s) ":" "")
        a (if (or (str/starts-with? a "aws-") (str/starts-with? a "amazon-")) a (str "aws-" a))]
    (get aliases a a)))

(defn vendor-icon-name
  "The name of the icon of `vendor` (AWS, Azure or Google) of the symbol called `symbol-name` (a variant:
  \"Service=Amazon S3\") made of a node called `layer-name` (maybe a path), nil when it has none. Original: $Cf."
  [vendor symbol-name layer-name]
  (let [d (some-> (second (re-matches #"^[^=]+=(.+)$" symbol-name))
                  str/trim str/lower-case
                  (str/replace #"\s+" "-")
                  (str/replace "---" "-"))
        g (last (str/split layer-name #"/"))]
    (case vendor
      "AWS" (if-let [[_ named] (or (re-matches #"^Arch_(.+?)_\d+$" g) (re-matches #"^Res_([^_]+).*_\d+$" g))]
              (aws-name named)
              (when d (aws-name d)))
      "Azure" (when-let [d (some-> d (str/replace #"[()]" ""))]
                (if (str/starts-with? d "azure-") d (str "azure-" d)))
      "Google" (when d (str "gcp-" d))
      nil)))

(defn- override-path [o] (mapv model/guid (get-in o [:guidPath :guids])))

(defn- resolve-node
  "The node at `path` (guids, each of a node in the one before) below the instance `start`, with what the
  overrides of its instances say of it laid over it. Throws {:reason} for a path that leads nowhere.
  Original: XCf."
  [by-id children start path]
  (when-not (and (seq path) (<= (count path) 32) (every? some? path)) (kiwi/reject! :invalid-objects))
  (loop [k start m path q [] depth 0 seen #{}]
    (let [id (some-> k :guid model/guid)]
      (when (or (nil? k) (>= depth 32) (contains? seen id)) (kiwi/reject! :invalid-hierarchy))
      (if (= "INSTANCE" (:type k))
        (let [symbol (get by-id (model/guid (or (:overriddenSymbolID k) (get-in k [:symbolData :symbolID]))))]
          (when-not (= "SYMBOL" (:type symbol)) (kiwi/reject! :invalid-objects))
          (recur symbol m (into (vec (get-in k [:symbolData :symbolOverrides])) q) (inc depth) (conj seen id)))
        (let [c (first m)
              found (filter #(or (= c (model/guid (:overrideKey %))) (= c (model/guid (:guid %)))) (get children id))
              _ (when-not (= 1 (count found)) (kiwi/reject! :invalid-objects))
              q (filter #(= c (first (override-path %))) q)
              own (filter #(= 1 (count (override-path %))) q)
              node (reduce (fn [node o] (merge node (dissoc o :guidPath))) (first found) own)]
          (if (= 1 (count m))
            node
            (recur node (rest m)
                   (map #(update-in % [:guidPath :guids] rest) (filter #(< 1 (count (override-path %))) q))
                   (inc depth) (conj seen id))))))))

(defn- resolved
  "`resolve-node`, nil for a path that leads nowhere."
  [by-id children start path]
  (try (resolve-node by-id children start path)
       (catch :default e (if (kiwi/error-of e) nil (throw e)))))

(defn- vendor-icon
  "The name of the icon of the cloud provider the thumbnail instance `thumb` is of, nil when it is of none.
  Original: aDf."
  [by-id children thumb]
  (let [symbol (get by-id (model/guid (or (:overriddenSymbolID thumb) (get-in thumb [:symbolData :symbolID]))))
        vendor (some->> (get by-id (model/parent-guid symbol)) :name str (re-find #"^(AWS|Azure|Google) - ") second)
        layer (first (sort-by #(get-in % [:parentIndex :position] "") (get children (model/guid (:guid symbol)))))]
    (when (and vendor (= "SYMBOL" (:type symbol)))
      (vendor-icon-name vendor (str (:name symbol)) (str (:name layer))))))

(defn shape-icons
  "`entries` with the icons of the instances of components that are shapes: the known ones (a database, a
  server rack, ...) as the icon they are, drawn in the colors and with the text the instance says; the
  others as the icon of their cloud provider when the library has it (`icon-exists?`), else the app icon.
  Original: lDf."
  [by-id children icon-exists? entries]
  (mapv (fn [{:keys [source] :as e}]
          (let [symbol (get by-id (model/guid (get-in source [:symbolData :symbolID])))
                definition (or (:platformShapeDefinition source) (:platformShapeDefinition symbol))
                shape? (and (= "INSTANCE" (:type source)) (= "SYMBOL" (:type symbol)) (= "SHAPE" (:behaviorType definition)))
                property (fn [k] (some #(when (= k (:property %)) (first (:nodePaths %))) (:propertyMapEntries definition)))
                find (fn [path] (when path (resolved by-id children source (mapv model/guid (:guids path)))))
                text (when shape? (find (property "TEXT")))]
            (cond
              (and shape? (get component-icons (:componentKey symbol)))
              (let [fill (find (property "FILL"))
                    stroke (find (property "STROKE_COLOR"))
                    colored? (or fill stroke)]
                (cond-> (-> e
                            (assoc :icon-name (get component-icons (:componentKey symbol)))
                            (assoc-in [:source :figma/text] text))
                  colored? (assoc-in [:source :figma/body] (merge (select-keys fill [:fillPaints]) (select-keys stroke [:strokePaints :strokeWeight :dashPattern])))
                  (not colored?) (assoc :icon-deco :fill)))

              shape?
              (let [thumb (find (:thumbnailNode definition))
                    named (some->> thumb (vendor-icon by-id children))
                    known? (and named (icon-exists? named))]
                (-> e
                    (assoc :icon-name (if known? named "app") :icon-deco (if known? :multicolor :outline))
                    (assoc-in [:source :figma/text] text)))

              :else e)))
        entries))

;; ---------------------------------------------------------------------------
;; Stamps

(def ^:private stamp-images
  "What each of FigJam's stamps (by the hash of its image) is. Original: DDf."
  {"933574dba7004721d4f0fe0ba0f4d5069e106383" {:icon-name "thumb-up" :color :green}
   "f54909c2377f2c9da84382594e98db7b2a5c5f8f" {:text "+1" :bold? true :color :purple}
   "3b83c9551d5d60e27ad4ca2f67cd10358a154401" {:icon-name "shape-star" :color :yellow}
   "aa22611268cdcc5c6a89b0fbfdb1acbf6d98378d" {:icon-name "thumb-down" :color :blue}
   "dc3494ceba62ff9ff7e2eda64109f63958b2ddd8" {:node-type "ELLIPSE" :color :orange}
   "af824a5efc8f5738e597b114e77ec693dc694783" {:icon-name "favorite" :color :pale-red}
   "c32fac5da104a7d1360acecfcf92d4df9cb5e51c" {:icon-name "question-mark" :color :orange}})

(def ^:private emoji-pattern
  (let [e "\\p{Emoji}(?:\\p{EMod}|[\\u{E0020}-\\u{E007E}]+\\u{E007F}|\\uFE0F?\\u20E3?)"]
    (js/RegExp. (str "^(?:\\p{RI}{2}|(?![#*\\d](?!\\uFE0F?\\u20E3))" e "(?:\\u200D" e ")*)$") "u")))

(defn- hex [^js bytes]
  (apply str (map #(.padStart (.toString % 16) 2 "0") (array-seq bytes))))

(defn- seen-paint? [p] (and (not= false (:visible p)) (not= 0 (:opacity p))))

(defn- stamp-of
  "What the stamp node `n` is (see `stamp-images`), nil when it is none we know. Original: FDf."
  [{:keys [type name fillPaints]}]
  (when (= "STAMP" type)
    (let [paints (filterv seen-paint? fillPaints)
          paint (first paints)
          hash (get-in paint [:image :hash])]
      (when (and (= 1 (count paints)) (= "IMAGE" (:type paint)))
        (or (when (and (instance? js/Uint8Array hash) (= 20 (.-length hash))) (get stamp-images (hex hash)))
            (when (and (= "stamp" (get-in paint [:image :name])) (string? name) (<= (count name) 64) (.test emoji-pattern name))
              {:text name :emoji? true :color :black}))))))

(defn stamps
  "`entries` with the stamps (and the eyeballs component) as what they are: an icon, or a text of the emoji
  or words they say, or a shape, in the color they are of. Original: IDf."
  [by-id entries]
  (mapv (fn [{:keys [source rect] :as e}]
          (let [symbol (get by-id (model/guid (get-in source [:symbolData :symbolID])))
                {:keys [icon-name text node-type color emoji? bold?] :as stamp}
                (or (stamp-of source)
                    (when (and (= "INSTANCE" (:type source)) (= "SYMBOL" (:type symbol)) (= "a92be0f6fbcdf92bddba290378e7ee12fda5a008" (:componentKey symbol)))
                      {:icon-name "eyeballs" :color :black}))]
            (if stamp
              (-> e
                  (assoc :stamp-style {:color color :deco :fill})
                  (cond-> icon-name (assoc :icon-name icon-name))
                  (update :source (fn [s]
                                    (let [s (-> s (dissoc :textData :nodeGenerationData) (assoc :figma/body {}) (dissoc :figma/text))
                                          s (cond-> s node-type (assoc :type node-type))]
                                      (cond-> s
                                        text (assoc :type "TEXT" :textAutoResize "HEIGHT"
                                                    :figma/text {:textData {:characters text}
                                                                 :fontName {:style (if bold? "Bold" "Regular")}
                                                                 :fontSize (* (:height rect) (if emoji? 1 0.6))
                                                                 :textAlignHorizontal "CENTER"
                                                                 :textAlignVertical "CENTER"}))))))
              e)))
        entries))

;; ---------------------------------------------------------------------------
;; Mind maps

(defn- tree-info
  "How the node `id` lies in a tree of text nodes: {:level :anchor :side :parent}, nil when it lies in none.
  A node whose parent is not among the entries starts a tree. Original: BDf (its inner function)."
  [by-id memo id depth]
  (when (>= depth 32) (kiwi/reject! :invalid-hierarchy))
  (if (contains? @memo id)
    (get @memo id)
    (when-let [{:keys [source rect]} (get by-id id)]
      (let [rule (:diagramLayoutRuleType source)
            spec (:diagramParentIndex source)]
        (when (and (= "TEXT" (:type source)) (or (= "TREE" rule) spec) (contains? #{nil "TREE"} rule))
          (let [parent-id (model/guid (:guid spec))
                _ (when (and spec (nil? parent-id)) (kiwi/reject! :invalid-objects))
                parent (get by-id parent-id)
                above (when parent (tree-info by-id memo parent-id (inc depth)))
                info (cond
                       above {:parent parent-id :level (inc (:level above)) :anchor (:anchor above)
                              :side (if (zero? (:level above))
                                      (if (< (+ (:x rect) (/ (:width rect) 2)) (+ (:x (:rect parent)) (/ (:width (:rect parent)) 2))) :left :right)
                                      (:side above))}
                       (nil? parent) {:level 0 :anchor (select-keys rect [:x :y])}
                       :else nil)]
            (when (and info (>= (:level info) 32)) (kiwi/reject! :invalid-hierarchy))
            (vswap! memo assoc id info)
            info))))))

(defn- order-key
  "Where a node comes among the nodes of its tree's level: the position its diagram says, else its own."
  [{:keys [id source]}]
  [(or (get-in source [:diagramParentIndex :position]) (get-in source [:parentIndex :position]) "") id])

(defn mind-maps
  "`entries` with the text nodes of trees as mind map nodes (each with its :mindmap, and its :parent the node
  above it), the connectors that only draw a tree's lines left out, and the nodes of a level in the order of
  their positions. Original: BDf."
  [entries]
  (let [by-id (into {} (map (juxt :id identity)) entries)
        memo (volatile! {})
        entries (mapv (fn [e]
                        (if-let [info (tree-info by-id memo (:id e) 0)]
                          (cond-> (assoc e :mindmap info) (:parent info) (assoc :parent (:parent info)))
                          e))
                      entries)
        diagram-parent (into {} (keep (fn [e] (when (:mindmap e) [(:id e) (model/guid (get-in e [:source :diagramParentIndex :guid]))]))) entries)
        tree-line? (fn [{:keys [source] :as e}]
                     (and (= "CONNECTOR" (:type source)) (= "DIAGRAM" (:connectorType source))
                          (let [from (model/guid (get-in source [:connectorStart :endpointNodeID]))
                                to (model/guid (get-in source [:connectorEnd :endpointNodeID]))]
                            (and (or (and from (= from (get diagram-parent to)))
                                     (and to (= to (get diagram-parent from))))
                                 (not (seq (get-in (or (:figma/text source) (when (:textData source) source)) [:textData :characters])))))))
        entries (vec (remove tree-line? entries))
        queues (volatile! (update-vals (group-by :parent (filter :mindmap entries)) #(vec (sort-by order-key %))))]
    (mapv (fn [e]
            (if (:mindmap e)
              (let [queue (get @queues (:parent e))]
                (vswap! queues assoc (:parent e) (subvec queue 1))
                (first queue))
              e))
          entries)))
