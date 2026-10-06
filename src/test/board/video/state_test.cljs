(ns board.video.state-test
  (:require [app.state.images :as images]
            [board.attachment.upload-overlay :as overlay]
            [board.video.state :as video]
            [board.video.views :as views]
            [cljs.test :refer [deftest is testing]]
            [uni.flow :as flow]))

(def file-id (random-uuid))
(def clip (random-uuid))
(def doc (random-uuid))
(def clip-attachment (random-uuid))
(def doc-attachment (random-uuid))

(defn- object [id attachment mime]
  {:item-id id :item-type :object
   :data {:object-type :attachment :attachment {:attachment-id attachment :mime-type mime :state :initiated}
          :rect {:x 0 :y 0 :width 320 :height 180}}})

(def db
  {:items {file-id {:woc {:items {clip (object clip clip-attachment "video/webm")
                                  doc (object doc doc-attachment "application/pdf")}}}}})

(def vk {:file-id file-id})

(deftest players-are-shown-and-put-away
  (testing "only video attachments with their player shown are listed"
    (is (empty? (flow/sub db ::video/videos-with-overlays vk)))
    (let [shown (-> db (video/show-player clip) (video/show-player doc))]
      (is (= [clip] (map :item-id (flow/sub shown ::video/videos-with-overlays vk))) "a file is not a video")
      (is (empty? (flow/sub (video/hide-player shown clip) ::video/videos-with-overlays vk)))))
  (testing "a deleted video has no player"
    (let [gone (-> db (assoc-in [:items file-id :woc :items clip :data :deleted] true) (video/show-player clip))]
      (is (empty? (flow/sub gone ::video/videos-with-overlays vk))))))

(deftest files-going-up-have-rings
  (is (nil? (flow/sub db ::overlay/uploading-objects vk)) "nothing is going up")
  (let [going (-> db (assoc-in [::images/uploads clip-attachment] 0.4))
        [{:keys [object progress]}] (flow/sub going ::overlay/uploading-objects vk)]
    (is (= clip (:item-id object)))
    (is (= 0.4 progress))
    (is (= 1 (count (flow/sub going ::overlay/uploading-objects vk))) "only the one that is going up")))

(deftest the-controls-skip-by-the-length-of-the-video
  (is (= [1 1] [(views/skip-back-seconds 20) (views/skip-forward-seconds 20)]))
  (is (= [1 5] [(views/skip-back-seconds 40) (views/skip-forward-seconds 40)]))
  (is (= [5 10] [(views/skip-back-seconds 90) (views/skip-forward-seconds 90)]))
  (is (= [10 30] [(views/skip-back-seconds 600) (views/skip-forward-seconds 600)])))

(deftest times-read-as-minutes-and-seconds
  (is (= "0:00" (views/time-text 0)))
  (is (= "0:07" (views/time-text 7.9)))
  (is (= "2:05" (views/time-text 125)))
  (is (= "1:02:03" (views/time-text 3723)))
  (is (= "0:00" (views/time-text js/NaN)))
  (is (= "0:00" (views/time-text js/Infinity))))
