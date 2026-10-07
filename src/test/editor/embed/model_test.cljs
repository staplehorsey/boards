(ns editor.embed.model-test
  (:require [cljs.test :refer [deftest is]]
            [editor.embed.model :as m]))

(deftest an-address-is-found-in-what-is-typed
  (is (= "https://example.com/a" (m/address " https://example.com/a ")))
  (is (= "https://example.com" (m/address "example.com")))
  (is (= "https://player.example.com/x" (m/address "<iframe width=\"560\" src=\"https://player.example.com/x\"></iframe>")))
  (is (nil? (m/address "a board name")))
  (is (nil? (m/address ""))))

(deftest known-providers-have-a-frame
  (is (= "https://www.youtube.com/embed/abc123" (:src (m/frame "https://www.youtube.com/watch?v=abc123&t=3"))))
  (is (= "https://www.youtube.com/embed/abc123" (:src (m/frame "https://youtu.be/abc123"))))
  (is (= "https://player.vimeo.com/video/76979871" (:src (m/frame "https://vimeo.com/76979871"))))
  (is (= "https://www.loom.com/embed/xyz" (:src (m/frame "https://www.loom.com/share/xyz"))))
  (is (= 152 (:height (m/frame "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"))))
  (is (= "https://www.figma.com/embed?embed_host=boards&url=https%3A%2F%2Fwww.figma.com%2Ffile%2FABC%2Fx"
         (:src (m/frame "https://www.figma.com/file/ABC/x"))))
  (is (nil? (m/frame "https://example.com/page")))
  (is (nil? (m/frame "not a url"))))
