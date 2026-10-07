(ns board.clipboard.apps.miro-test
  (:require [board.clipboard.apps.miro.read :as miro]
            [board.clipboard.apps.palette :as palette]
            [cljs.test :refer [deftest is]]
            [goog.string :as gstring]
            [theme.model :as theme]))

(defn- envelope
  "The HTML Miro writes for `doc`: its JSON, every byte up by 59, in a comment of a data-meta attribute."
  [doc]
  (let [bytes (.encode (js/TextEncoder.) (js/JSON.stringify (clj->js doc)))
        shifted (js/Uint8Array. (.-length bytes))]
    (dotimes [i (.-length bytes)] (aset shifted i (mod (+ (aget bytes i) 59) 256)))
    (str "<meta charset=\"utf-8\"><div data-meta=\""
         (gstring/htmlEscape (str "<!--(miro-data-v1)" (js/btoa (apply str (map #(js/String.fromCharCode %) (array-seq shifted))))
                                  "(/miro-data-v1)-->"))
         "\"><p>text</p></div>")))

(def ^:private widget {:id "1" :widgetData {:type "sticker" :json {:style "{\"sbc\":\"#fff9b1\"}" :text "<p>hi</p>"}}})

(defn- doc [& {:as over}]
  (merge {:host "miro.com" :version 2 :data {:objects [widget]}} over))

(deftest reads-the-widgets-a-clipboard-carries
  (let [{:keys [payload fingerprint error]} (miro/read-clip {:html (envelope (doc))})]
    (is (nil? error))
    (is (string? fingerprint))
    (is (= 1 (count (get-in payload [:data :objects]))))
    ;; A style written as JSON text is read.
    (is (= {:sbc "#fff9b1"} (get-in payload [:data :objects 0 :widgetData :json :style])))))

(deftest the-same-widgets-have-the-same-fingerprint
  (is (= (:fingerprint (miro/read-clip {:html (envelope (doc))}))
         (:fingerprint (miro/read-clip {:html (envelope (doc))}))))
  (is (not= (:fingerprint (miro/read-clip {:html (envelope (doc))}))
            (:fingerprint (miro/read-clip {:html (envelope (doc :data {:objects []}))})))))

(deftest refuses-what-miro-did-not-write
  (is (= {:error {:reason :invalid-host}} (miro/read-clip {:html (envelope (doc :host "example.com"))})))
  (is (= {:error {:reason :unsupported-version}} (miro/read-clip {:html (envelope (doc :version 3))})))
  (is (= {:error {:reason :invalid-objects}} (miro/read-clip {:html (envelope (doc :data {:objects {}}))})))
  (is (= {:error {:reason :too-deep :limit 32}}
         (miro/read-clip {:html (envelope (doc :data {:objects (reduce (fn [x _] [x]) [] (range 40))}))}))))

(deftest ignores-html-that-is-not-miros
  (is (nil? (miro/read-clip {:html "<p>just text</p>"})))
  (is (nil? (miro/read-clip {:html nil})))
  (is (nil? (miro/read-clip {:html "<div data-meta=\"something else\"></div>"}))))

(deftest a-broken-envelope-is-an-error
  (is (= {:error {:reason :invalid-envelope}}
         (miro/read-clip {:html "<div data-meta=\"&lt;!--(miro-data-v1)AAAA\"></div>"})))
  ;; Bytes that are no text.
  (is (= {:error {:reason :invalid-data}}
         (miro/read-clip {:html "<div data-meta=\"&lt;!--(miro-data-v1)AAAA(/miro-data-v1)--&gt;\"></div>"}))))

(deftest shapes-take-the-color-and-deco-the-original-gave
  ;; What the reference made of shapes of these fills.
  (let [t (theme/resolve-theme nil)]
    (is (= {:key :yellow :deco :fill} (select-keys (palette/shape-style t "#8fd14f") [:key :deco])))
    (is (= {:key :red :deco :fill} (select-keys (palette/shape-style t "#f24726") [:key :deco])))
    (is (= {:key :blue :deco :fill} (select-keys (palette/shape-style t "#2d9bf0") [:key :deco])))
    ;; A light fill is only an outline.
    (is (= {:key :brown :deco :outline} (select-keys (palette/shape-style t "#e6e6e6") [:key :deco])))
    (is (= {:key :white :deco :outline} (select-keys (palette/shape-style t "#ffffff") [:key :deco])))))

(deftest stickers-take-the-nearest-sticky-color
  (let [t (theme/resolve-theme nil)]
    (is (= :yellow (:key (palette/sticker-style t "#fff9b1"))))
    (is (= :red (:key (palette/sticker-style t "#f24726"))))
    (is (= :blue (:key (palette/sticker-style t "#a6ccf5"))))
    ;; A grey one only takes a neutral color.
    (is (= :silver (:key (palette/sticker-style t "#808080"))))))
