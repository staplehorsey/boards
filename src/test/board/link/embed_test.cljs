(ns board.link.embed-test
  (:require [board.link.embed :as embed]
            [cljs.test :refer [deftest is testing]]))

(def loom-id "0123456789abcdef0123456789abcdef")

(deftest youtube
  (testing "the watch page, the short address and the embed address are one video"
    (doseq [url ["https://www.youtube.com/watch?v=dQw4w9WgXcQ" "https://youtu.be/dQw4w9WgXcQ" "https://www.youtube.com/embed/dQw4w9WgXcQ"
                 "http://youtube.com/watch?v=dQw4w9WgXcQ&feature=share"]]
      (is (= "https://www.youtube.com/embed/dQw4w9WgXcQ" (embed/iframe-url (embed/parse url))) url)
      (is (= "https://www.youtube.com/watch?v=dQw4w9WgXcQ" (embed/original-url (embed/parse url))) url)))
  (testing "a start time comes from t or start, as seconds or as 1m5s"
    (is (= 65 (:start (embed/parse "https://www.youtube.com/watch?v=abc&t=1m5s"))))
    (is (= 30 (:start (embed/parse "https://youtu.be/abc?t=30"))))
    (is (= 7 (:start (embed/parse "https://www.youtube.com/watch?v=abc&start=7"))))
    (is (= "https://www.youtube.com/embed/abc?start=65" (embed/iframe-url (embed/parse "https://www.youtube.com/watch?v=abc&t=1m5s"))))
    (is (= "https://www.youtube.com/watch?v=abc&start=65" (embed/original-url (embed/parse "https://www.youtube.com/watch?v=abc&t=1m5s")))))
  (testing "nocookie keeps its host and controls=0 its flag"
    (is (= "https://www.youtube-nocookie.com/embed/abc" (embed/iframe-url (embed/parse "https://www.youtube-nocookie.com/embed/abc"))))
    (is (= "https://www.youtube.com/embed/abc?controls=0" (embed/iframe-url (embed/parse "https://www.youtube.com/embed/abc?controls=0")))))
  (testing "a page that is not a video is not an embed"
    (is (nil? (embed/parse "https://www.youtube.com/")))
    (is (nil? (embed/parse "https://www.youtube.com/feed/subscriptions")))))

(deftest vimeo
  (is (= "https://player.vimeo.com/video/76979871" (embed/iframe-url (embed/parse "https://vimeo.com/76979871"))))
  (is (= "https://vimeo.com/76979871" (embed/original-url (embed/parse "https://vimeo.com/76979871"))))
  (testing "a private video's hash and a start time are kept"
    (is (= "https://player.vimeo.com/video/76979871?h=abcdef0123" (embed/iframe-url (embed/parse "https://vimeo.com/76979871/abcdef0123"))))
    (is (= "https://player.vimeo.com/video/76979871#t=30s" (embed/iframe-url (embed/parse "https://vimeo.com/76979871#t=30s"))))))

(deftest loom
  (let [share (str "https://www.loom.com/share/" loom-id)]
    (is (= (str "https://www.loom.com/embed/" loom-id) (embed/iframe-url (embed/parse share))))
    (is (= (str "https://www.loom.com/embed/" loom-id "?t=12") (embed/iframe-url (embed/parse (str share "?t=12")))))
    (is (= share (embed/original-url (embed/parse (str "https://www.loom.com/embed/" loom-id)))))
    (is (nil? (embed/parse "https://www.loom.com/share/notanid")))))

(deftest other-providers
  (testing "they have embed addresses, though only the videos play on a card"
    (is (= :figma (:type (embed/parse "https://www.figma.com/file/abcdefghijklmnopqrstuv/Design"))))
    (is (re-find #"^https://www\.figma\.com/embed\?embed_host=boards&url=" (embed/iframe-url (embed/parse "https://www.figma.com/file/abcdefghijklmnopqrstuv/Design"))))
    (is (= "https://codepen.io/alice/embed/xyz?default-tab=result-box" (embed/iframe-url (embed/parse "https://codepen.io/alice/pen/xyz"))))
    (is (= "https://airtable.com/embed/shrABC123" (embed/iframe-url (embed/parse "https://airtable.com/shrABC123"))))
    (is (= "https://www.canva.com/design/DAF1/view?embed&meta" (embed/iframe-url (embed/parse "https://www.canva.com/design/DAF1/view")))))
  (testing "an address of no provider is no embed"
    (doseq [url ["https://example.com/watch?v=abc" "not a url" "" nil "javascript:alert(1)" "ftp://youtube.com/watch?v=abc"]]
      (is (nil? (embed/parse url)) (pr-str url)))))

(deftest video-embeds
  (let [v (embed/video-embed "https://www.youtube.com/watch?v=abc")]
    (is (= "//www.youtube.com/embed/abc" (:play-url v)))
    (is (= {:width 560 :height 315} (:size v)))
    (is (= "YouTube" (:name v)))
    (is (embed/playable-url? (:play-url v))))
  (is (= {:width 640 :height 360} (:size (embed/video-embed "https://vimeo.com/76979871"))))
  (is (nil? (embed/video-embed "https://codepen.io/alice/pen/xyz")) "only videos play on a card")
  (testing "only the known players are loaded in a frame"
    (is (embed/playable-url? "//player.vimeo.com/video/1"))
    (is (not (embed/playable-url? "//evil.example/embed/x")))
    (is (not (embed/playable-url? "https://www.youtube.com/embed/x")) "the address is kept without its scheme")
    (is (not (embed/playable-url? nil)))))
