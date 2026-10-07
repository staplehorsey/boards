(ns board.attachment.model
  "What an attachment object holds (its :attachment map) and what is known
  about a file from its MIME type. Original: the attachment accessors
  (PC, TC, RC, RYb, fZb, $C; main.js:199977-200110), the MIME table (aWb,
  main.js:435089) with its categories (YVb), and the size formatter (yZb)."
  (:require [clojure.string :as str]))

(def categories
  "Original: YVb. A category's name and color, for files whose MIME type has
  none of its own."
  {:video {:name "Video" :color "oklch(51% 0.255129 301)"}
   :other {:name "File" :color "oklch(47% 0.032202 248)"}
   :book {:name "Book" :color "#897A5F"}
   :font {:name "Font" :color "oklch(47% 0.032202 248)"}
   :document {:name "Document" :color "oklch(61% 0.148288 249)"}
   :calendar {:name "Calendar" :color "oklch(60% 0.1775 16)"}
   :image {:name "Image" :color "oklch(57% 0.220195 280)"}
   :audio {:name "Audio" :color "oklch(60% 0.2423 322)"}
   :spreadsheet {:name "Spreadsheet" :color "#207868"}
   :presentation {:name "Presentation" :color "#E8833A"}
   :archive {:name "Archive" :color "oklch(47% 0.032202 248)"}
   :text {:name "Text" :color "oklch(47% 0.032202 248)"}})

(def mime-types
  "Original: aWb. MIME type -> {:category :ext :name :color :banned? :alt}."
  {"audio/3gpp2" {:category :audio :ext "3g2"}
   "video/ogg" {:category :video :ext "ogv"}
   "application/vnd.mozilla.xul+xml" {:name "XML Data" :category :text :ext "xul"}
   "application/vnd.microsoft.portable-executable" {:name "Windows Executable" :category :other :ext "exe" :banned? true}
   "text/html" {:name "HTML" :category :text :ext "html"}
   "application/vnd.ms-fontobject" {:category :font :ext "eot"}
   "application/json" {:name "JSON data" :category :text :ext "json"}
   "text/css" {:category :text :name "Stylesheet" :ext "css"}
   "application/gzip" {:category :archive :ext "gz"}
   "application/epub+zip" {:category :book :ext "epub"}
   "application/vnd.oasis.opendocument.presentation" {:name "OpenDocument presentation" :category :presentation :ext "odp"}
   "application/vnd.rar" {:category :archive :ext "rar"}
   "image/gif" {:category :image :ext "gif"}
   "video/x-motion-jpeg" {:category :video :ext "mjpg"}
   "application/x-csh" {:category :text :ext "csh"}
   "image/png" {:category :image :ext "png"}
   "video/quicktime" {:category :video :ext "mov"}
   "text/javascript" {:category :text :name "JavaScript" :ext "js"}
   "application/vnd.openxmlformats-officedocument.wordprocessingml.document" {:name "Microsoft Word" :category :document :ext "docx"}
   "audio/midi" {:category :audio :ext "midi"}
   "application/vnd.apple.installer+xml" {:name "Apple Installer" :category :other :ext "mpkg" :banned? true}
   "application/x-cdf" {:category :audio :ext "cda"}
   "audio/x-midi" {:category :audio :ext "midi"}
   "font/woff2" {:category :font :ext "woff2"}
   "application/xhtml+xml" {:name "HTML" :category :text :ext "xhtml"}
   "application/vnd.visio" {:name "Microsoft Visio" :category :document :ext "vsd"}
   "font/ttf" {:category :font :ext "ttf"}
   "text/calendar" {:name "iCalendar" :category :calendar :ext "ics"}
   "audio/mp3" {:category :audio :ext "mp3"}
   "application/vnd.amazon.ebook" {:name "eBook" :category :book :ext "azw"}
   "application/ld+json" {:name "JSON data" :category :text :ext "jsonld"}
   "application/x-bzip2" {:category :archive :ext "bz2"}
   "video/mpeg" {:category :video :ext "mpeg"}
   "image/tiff" {:category :image :ext "tiff"}
   "application/x-sh" {:category :text :ext "sh"}
   "image/vnd.microsoft.icon" {:category :image :ext "ico"}
   "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" {:name "Microsoft Excel" :category :spreadsheet :ext "xlsx"}
   "font/otf" {:category :font :ext "otf"}
   "audio/3gpp" {:category :audio :ext "3gp"}
   "application/vnd.ms-excel" {:name "Microsoft Excel" :category :spreadsheet :ext "xls"}
   "application/x-httpd-php" {:name "PHP" :category :text :ext "php"}
   "application/ogg" {:category :video :ext "ogx"}
   "application/x-executable" {:name "Windows Executable" :category :other :ext "exe" :banned? true}
   "application/rtf" {:name "Rich text" :category :text :ext "rtf"}
   "audio/ogg" {:category :audio :ext "oga"}
   "application/pdf" {:category :document :ext "pdf" :color "oklch(60% 0.1775 16)"}
   "image/apng" {:category :image :ext "apng"}
   "audio/webm" {:category :audio :ext "weba"}
   "application/msword" {:name "Microsoft Word" :category :document :ext "doc"}
   "application/zip" {:category :archive :ext "zip"}
   "application/x-msdownload" {:name "Windows Executable" :category :other :ext "exe" :banned? true}
   "video/3gpp2" {:category :video :ext "3g2"}
   "application/java-archive" {:name "Java Archive" :category :other :ext "jar" :color "oklch(47% 0.032202 248)"}
   "image/avif" {:category :image :ext "avif"}
   "font/woff" {:category :font :ext "woff"}
   "audio/mpeg" {:category :audio :ext "mp3"}
   "text/markdown" {:category :text :name "Markdown" :ext "md"}
   "text/xml" {:name "XML Data" :category :text :ext "xml"}
   "application/x-bzip" {:category :archive :ext "BZ"}
   "application/x-abiword" {:name "AbiWord" :category :document :ext "abw"}
   "application/vnd.oasis.opendocument.spreadsheet" {:name "OpenDocument spreadsheet" :category :spreadsheet :ext "ods"}
   "application/x-gzip" {:category :archive :ext "gz"}
   "video/mp2t" {:category :video :ext "ts"}
   "image/svg+xml" {:category :image :ext "svg"}
   "audio/wav" {:category :audio :ext "wav"}
   "video/webm" {:category :video :ext "webm"}
   "application/x-zip-compressed" {:category :archive :ext "zip"}
   "image/webp" {:category :image :ext "webp"}
   "video/x-msvideo" {:category :video :ext "avi"}
   "application/xml" {:name "XML Data" :category :text :ext "xml"}
   "image/heic" {:category :other :ext "heic"}
   "application/vnd.ms-powerpoint" {:name "Microsoft PowerPoint" :category :presentation :ext "ppt"}
   "application/atom+xml" {:name "XML Data" :category :text :ext "xml"}
   "application/vnd.oasis.opendocument.text" {:name "OpenDocument" :category :document :ext "odt"}
   "image/bmp" {:category :image :ext "bmp"}
   "application/octet-stream" {:category :other :name "Binary data" :ext "bin"}
   "image/jpeg" {:category :image :ext "jpg" :alt ["jpeg"]}
   "audio/opus" {:category :audio :ext "opus"}
   "video/3gpp" {:category :video :ext "3gp"}
   "audio/aac" {:category :audio :ext "aac"}
   "video/mp4" {:category :video :ext "mp4"}
   "application/x-7z-compressed" {:category :archive :ext "7z"}
   "application/x-tar" {:category :archive :ext "tar"}
   "text/csv" {:category :spreadsheet :name "Tabular data" :ext "csv"}
   "text/plain" {:category :text :ext "txt"}
   "application/x-freearc" {:category :archive :ext "arc"}
   "application/vnd.openxmlformats-officedocument.presentationml.presentation" {:name "Microsoft PowerPoint" :category :presentation :ext "pptx"}})

(defn mime-info
  "What is known of `mime-type` for `key` (:category, :ext, :name or :color):
  its table entry's, else its category's. Original: kWb."
  [mime-type key]
  (let [entry (get mime-types mime-type)
        prefix (some-> mime-type (str/split #"/" 2) first keyword)
        category (or (:category entry) (if (contains? categories prefix) prefix :other))]
    (if (= :category key)
      category
      (or (get entry key) (get-in categories [category key])))))

(def ^:private extension-mime
  "File extension -> MIME type, for files the browser gave no type. Original:
  GGi."
  (into {} (for [[mime {:keys [ext alt]}] (reverse (sort-by key mime-types))
                 e (cons ext alt)]
             [(str/lower-case e) mime])))

(defn file-extension
  "The text after the last dot of `file-name`, if any. Original: VDa."
  [file-name]
  (let [i (some-> file-name (str/last-index-of "."))]
    (when (and i (pos? i) (< (inc i) (count file-name))) (subs file-name (inc i)))))

(defn mime-type-of
  "The MIME type of `file` (a JS File): its own, else guessed from its name's
  extension. Original: bQb."
  [^js file]
  (let [type (.-type file)]
    (if (seq type)
      type
      (or (some-> (file-extension (.-name file)) str/lower-case extension-mime) "application/octet-stream"))))

;; ---------------------------------------------------------------------------
;; The :attachment map

(defn attachment
  "Original: PC. An attachment object's attachment."
  [object] (get-in object [:data :attachment]))

(defn kind
  "Original: $C / wF. :image, :video, :document … by the attachment's MIME
  type."
  [attachment] (mime-info (:mime-type attachment) :category))

(defn kind-of? [object kinds]
  (contains? (set (if (coll? kinds) kinds [kinds])) (kind (attachment object))))

(defn media?
  "Whether the attachment shows an image or a video (xF with #{:video :image}):
  those take the picture's size, lock their aspect ratio and resize in height."
  [object] (kind-of? object #{:video :image}))

(defn image? [object] (= :image (kind (attachment object))))

(defn extension
  "The file type shown on its icon. Original: uZb."
  [{:keys [mime-type file-name]}]
  (or (mime-info mime-type :ext) (file-extension file-name)))

(defn display-name
  "The name shown: the override, else the file's without its extension.
  Original: BZb."
  [{:keys [file-name file-name-override]}]
  (or file-name-override
      (let [i (when file-name (str/last-index-of file-name "."))]
        (if i (subs file-name 0 i) file-name))))

(defn natural-size [attachment] (get-in attachment [:metadata :natural-size]))

(defn size-text
  "A byte count as \"14 B\" or \"1.5 KB\". Original: yZb (binary units, one
  decimal)."
  [bytes]
  (let [units ["B" "KB" "MB" "GB" "TB" "PB" "EB" "ZB" "YB"]
        i (min (if (zero? bytes) 0 (js/Math.floor (/ (js/Math.log10 bytes) (js/Math.log10 1024)))) (dec (count units)))
        v (/ bytes (js/Math.pow 1024 i))]
    (if (or (zero? i) (zero? (mod v 1)))
      (str (js/Math.trunc v) " " (units i))
      (str (.toFixed v 1) " " (units i)))))

(defn info-text
  "The line under a file's name: its type and size. Original: CZb."
  [{:keys [file-name file-name-override mime-type file-size]}]
  (str (if file-name-override file-name (mime-info mime-type :name)) " · " (size-text (or file-size 0))))

;; ---------------------------------------------------------------------------
;; Frame, size, flip: what the context bar of a picture changes

(def frame-padding
  "How far a picture's frame reaches beyond it on every side. Original: y7b."
  8)

(defn framed? [object] (boolean (get-in object [:data :style :frame])))

(defn turned?
  "Whether the picture lies a quarter or three quarters turned (its width and
  height are then the picture's height and width). Original: r7b."
  [object]
  (contains? #{90 270} (get-in object [:data :angle])))

(defn pdf? [object] (= "pdf" (extension (attachment object))))

(defn completed? [object] (= :completed (:state (attachment object))))

(defn natural-picture-size
  "The size the picture has at 100%: the size it was added at (the part of it
  the crop leaves), swapped when turned. Original: w7b."
  [object]
  (let [{:keys [width height]} (or (get-in object [:data :size]) (natural-size (attachment object)))
        {cw :width ch :height} (get-in object [:data :crop])]
    (when (and width height)
      (let [w (* width (or cw 1))
            h (* height (or ch 1))]
        (if (turned? object) {:width h :height w} {:width w :height h})))))

(defn- rounded-out
  "Original: Sq."
  [{:keys [x y width height]}]
  {:x (js/Math.floor x) :y (js/Math.floor y) :width (js/Math.ceil width) :height (js/Math.ceil height)})

(defn- outset-all [{:keys [x y width height]} d]
  {:x (- x d) :y (- y d) :width (+ width (* 2 d)) :height (+ height (* 2 d))})

(defn- inset-all [{:keys [x y width height]} d]
  {:x (+ x d) :y (+ y d) :width (- width (* 2 d)) :height (- height (* 2 d))})

(defn picture-rect
  "The part of the rect the picture fills: without the frame. Original: sF."
  [object]
  (let [rect (get-in object [:data :rect])
        inner (if (framed? object) (inset-all rect frame-padding) rect)
        {nw :width nh :height} (natural-picture-size object)]
    (rounded-out (if (and nw (pos? nw)) (assoc inner :height (* nh (/ (:width inner) nw))) inner))))

(defn at-100?
  "Whether the picture is at its natural size. Original: z7b."
  [object]
  (let [{:keys [width height]} (picture-rect object)
        natural (natural-picture-size object)]
    (and (some? natural) (= width (:width natural)) (= height (:height natural)))))

(defn with-frame
  "`object` with its frame on or off; the frame is added around the picture,
  and removed from around it, the picture keeping its shape. Original: KRg."
  [object on?]
  (if (= on? (framed? object))
    object
    (let [rect (get-in object [:data :rect])]
      (-> object
          (assoc-in [:data :style :frame] on?)
          (assoc-in [:data :rect] (rounded-out (if on?
                                                 (outset-all rect frame-padding)
                                                 (picture-rect object))))))))

(defn scaled-to-100
  "`object` at the natural size of its picture, from the same top left corner.
  Original: LRg."
  [object]
  (if-let [natural (natural-picture-size object)]
    (let [{:keys [x y]} (get-in object [:data :rect])
          size (if (framed? object)
                 (outset-all (assoc natural :x 0 :y 0) frame-padding)
                 natural)]
      (assoc-in object [:data :rect] (rounded-out {:x x :y y :width (:width size) :height (:height size)})))
    object))

(defn flipped
  "`object` mirrored left to right as it looks: a picture lying on its side
  is mirrored the other way round in its own axes. Original: s7b."
  [object]
  (update-in object [:data (if (turned? object) :flip-v :flip-h)] not))
