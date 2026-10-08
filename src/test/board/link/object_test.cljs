(ns board.link.object-test
  (:require [board.link.object :as link]
            [board.object.render :as render]
            [board.object.play-button :as play]
            [cljs.test :refer [deftest is testing use-fixtures]]
            [theme.model :as theme]))

(def context {:theme (theme/resolve-theme nil)})

;; Text is measured on a canvas, and a link's fallback icon is at the page's origin, which node has
;; neither of: stand-ins (a character is half a font size wide), taken away after the tests.
(defn- install-browser! []
  (let [ctx #js {:font "" :measureText (fn [s] (this-as c #js {:width (* (count s) 0.5 (js/parseFloat (.-font c)))}))}]
    (set! (.-document js/globalThis) #js {:createElement (fn [_] #js {:getContext (fn [_] ctx)})})
    (set! (.-location js/globalThis) #js {:origin "http://boards.test"})))

(defn- uninstall-browser! []
  (js-delete js/globalThis "document")
  (js-delete js/globalThis "location"))

(use-fixtures :once {:before install-browser! :after uninstall-browser!})

(defn link-object [data]
  {:item-id (random-uuid) :item-type :object
   :data (merge {:object-type :link :link-type :web :rect {:x 100 :y 200 :width 24 :height 24}} data)})

(def png "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")

(deftest data-uris-are-pictures-of-a-bounded-size
  (is (= png (link/safe-data-uri png link/max-icon-chars)))
  (is (nil? (link/safe-data-uri png 20)) "too long")
  (is (nil? (link/safe-data-uri nil 100)))
  (is (nil? (link/safe-data-uri "https://example.com/x.png" link/max-icon-chars)) "an address is not a data URI")
  (is (nil? (link/safe-data-uri "data:text/html;base64,PHNjcmlwdD4=" link/max-icon-chars)) "not a picture")
  (is (nil? (link/safe-data-uri "data:image/svg+xml;base64,PHN2Zz4=" link/max-icon-chars)) "svg can carry scripts")
  (is (nil? (link/safe-data-uri (str png "\"onload=\"x") link/max-icon-chars)) "no markup after it"))


(deftest a-plain-link-is-its-icon-and-address
  (let [o (render/render-object (link-object {:url "https://example.com/page"}) context)]
    (is (= {:x 100 :y 200 :width 24 :height 24} (get-in o [:data :rect])))
    (is (not (link/card? o)))
    (is (not (link/playable? o)))
    (is (nil? (get-in o [:data :play-url])))))

(deftest a-link-with-a-picture-is-a-card
  (testing "the card is its picture, as big as :size, with the frame round it; the title hangs under the frame"
    (let [o (render/render-object (link-object {:url "https://example.com/page" :enrich-image png :enrich-title "A page"
                                                :size {:width 400 :height 200}})
                                  context)
          {:keys [x y width height]} (get-in o [:data :rect])]
      (is (link/card? o))
      (is (= [100 200 416] [x y width]))
      (is (= (+ 8 200 8) height))
      (is (= (+ y height) (get-in o [:data :text-rect :y])) "the title is under the frame")
      (is (true? (get-in o [:data :lock-aspect])) "a card keeps its shape when resized")
      (is (not (link/playable? o)) "no video to play")))
  (testing "a card keeps the width it was resized to, and its picture follows"
    (let [o (render/render-object (link-object {:url "https://example.com/page" :enrich-image png :size {:width 400 :height 200}
                                                :rect {:x 0 :y 0 :width 216 :height 100}})
                                  context)]
      (is (= 216 (get-in o [:data :rect :width])))
      (is (= 100 (:height (:picture (link/card-layout o))))))))

(deftest a-video-link-has-its-players-address-and-size
  (let [o (render/render-object (link-object {:url "https://www.youtube.com/watch?v=dQw4w9WgXcQ" :enrich-image png}) context)]
    (is (= :youtube (get-in o [:data :link-type])))
    (is (= "//www.youtube.com/embed/dQw4w9WgXcQ" (link/embed-url o)))
    (is (= {:width 560 :height 315} (get-in o [:data :size])))
    (is (link/web-link? o) "it still opens as a link")
    (is (link/playable? o))
    (testing "the play button is in the middle of the card, 50 across at a height of 300"
      (let [{:keys [x y width height]} (get-in o [:data :rect])
            b (play/rect o)]
        (is (= (+ x (/ width 2)) (+ (:x b) (/ (:width b) 2))))
        (is (= (+ y (/ height 2)) (+ (:y b) (/ (:height b) 2))))
        (is (< (js/Math.abs (- (:width b) (* 50 (/ height 300)))) 0.0001)))))
  (testing "without its picture it is a card of the player's size, still with the video to play"
    (let [o (render/render-object (link-object {:url "https://vimeo.com/76979871"}) context)]
      (is (= "//player.vimeo.com/video/76979871" (link/embed-url o)))
      (is (link/card? o))
      (is (link/playable? o))
      (is (= {:x 100 :y 200 :width 656 :height 376} (get-in o [:data :rect])))))
  (testing "changing the address to a plain page takes the video away"
    (let [o (-> (link-object {:url "https://youtu.be/abc"}) (render/render-object context)
                (assoc-in [:data :url] "https://example.com/") (render/render-object context))]
      (is (= :web (get-in o [:data :link-type])))
      (is (nil? (link/embed-url o))))))

(deftest a-link-has-a-text-of-its-own
  (let [o (render/render-object (link-object {:url "https://example.com/page"
                                              :content {(random-uuid) {:tag :p :idx "12" :content ["Home page"]}}})
                                context)]
    (is (< 24 (:width (get-in o [:data :text-rect]))))
    (is (= "Home page" (apply str (map #(get-in % [:content 0]) (vals (get-in o [:data :content]))))))
    (is (re-find #"Home" (pr-str (get-in o [:data :gfx]))) "drawn instead of the address")
    (is (not (re-find #"example\.com" (pr-str (get-in o [:data :gfx :children])))) "not the address")))

(defn- board-link [data]
  (link-object (merge {:link-type :boards :url "/board-abc" :thumbnail-url "/board-abc/thumbnail" :icon-name "wx-boards-board-v3"
                       :content {(random-uuid) {:tag :p :idx "12" :content ["Plan"]}}
                       :rect {:x 120 :y 240 :width 302 :height 204}}
                      data)))

(deftest a-link-to-a-board-is-its-title-over-its-thumbnail
  (let [o (render/render-object (board-link {}) context)
        {:keys [rect content-rect text-rect tsized style]} (:data o)]
    (testing "a card as wide as the thumbnail with the room round it, as high as the title and thumbnail need on the grid"
      (is (= {:x 120 :y 240 :width 302 :height 204} rect))
      (is (zero? (mod (:height rect) 12)))
      (is (true? tsized)))
    (testing "the title is after the icon, at the top of the room it has"
      (is (= {:x 120 :y 240 :width 302 :height 46} content-rect))
      (is (= {:x 162 :y 249 :height 24} (select-keys text-rect [:x :y :height]))))
    (is (= {:vertical-align :top :text-align :left} (select-keys style [:vertical-align :text-align])))
    (is (link/resizable? o))
    (is (not (link/resizable? (render/render-object (link-object {:url "https://example.com/"}) context))))))

(deftest a-card-keeps-the-width-it-is-resized-to
  (let [o (render/render-object (board-link {:tsized true :rect {:x 0 :y 0 :width 402 :height 204}}) context)]
    (is (= 402 (get-in o [:data :rect :width])))
    (is (= 0 (mod (get-in o [:data :rect :height]) 12)))
    (is (< 204 (get-in o [:data :rect :height])) "taller with its wider picture")))
