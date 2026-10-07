(ns items.state.tip-test
  (:require [board.attachment.deleted-overlay :as deleted]
            [board.object.render :as render]
            [cljs.test :refer [deftest is testing]]
            [geom.paper :as paper]
            [items.state.tip :as tip]
            [uni.flow :as flow]))

(def ^:private tipped {:item-id :a :data {:tip? true}})
(def ^:private plain {:item-id :b :data {}})

(deftest a-tip-is-an-object-with-the-flag
  (is (tip/tip? tipped))
  (is (not (tip/tip? plain))))

(deftest the-flag-toggles-and-goes-with-its-key
  (is (= {:tip? true} (:data (tip/toggle-object-tip plain))))
  (is (= {} (:data (tip/toggle-object-tip tipped)))))

(deftest tips-are-the-live-flagged-objects
  (is (= #{:a} (set (keys (tip/tips-in {:a tipped :b plain :c (assoc tipped :deleted true)}))))))

(deftest the-highlight-follows-what-can-be-done
  (let [sub #(flow/sub {} ::tip/file-highlight-type %)]
    (is (nil? (sub :board)) "nothing is on")
    (is (= {:background "#FFEFF1" :border "oklch(74% 0.162261 16)"} (tip/highlight-colors :remove)))
    (is (= {:background "oklch(98% 0.0147 70)" :border "oklch(80% 0.1281 70)"} (tip/highlight-colors :set)))
    (is (nil? (tip/highlight-colors nil)))))

(deftest only-admins-set-tips-and-only-in-templates
  (let [db {:user {:platform-admin true}
            :item-ids {:board {:parent-id :section}}
            :items {:section {:woc {:items {:board {:item-id :board :data {:template? true}}}}}}}]
    (is (true? (flow/sub db ::tip/can-set-in-file? :board)))
    (is (false? (flow/sub (assoc-in db [:user :platform-admin] false) ::tip/can-set-in-file? :board)))
    (is (false? (flow/sub (update-in db [:items :section :woc :items :board :data] dissoc :template?) ::tip/can-set-in-file? :board)))))

(deftest highlighting-toggles-and-a-new-file-turns-it-off
  (let [db (tip/toggle-highlight-tips-enabled {})]
    (is (true? (flow/sub db ::tip/highlight-tips-enabled?)))
    (is (false? (flow/sub (tip/toggle-highlight-tips-enabled db) ::tip/highlight-tips-enabled?)))
    (is (true? (flow/sub (tip/set-remove-tips-hovered db true) ::tip/remove-tips-hovered?)))))

(deftest a-deleted-picture-says-why-it-is-gone
  (let [att (fn [state] {:data {:object-type :attachment :attachment {:state state :mime-type "image/png"}}})]
    (is (deleted/deleted-media? (att :deleted)))
    (is (not (deleted/deleted-media? (att :ready))))
    (is (not (deleted/deleted-media? (assoc-in (att :deleted) [:data :attachment :mime-type] "application/pdf"))) "a file shows its card")
    (is (= "This content is no longer available" (deleted/message nil)))
    (is (= "Unable to copy attachment: you do not have access to the original" (deleted/message :no-access)))
    (is (= "Unable to copy attachment: source file is too large" (deleted/message :attachment-size-limit)))
    (is (= "Unable to copy attachment: destination workspace has run out of storage" (deleted/message :attachment-storage-limit)))))

(deftest a-cross-is-both-diagonals
  (let [o (render/render-object {:item-id :x :data {:object-type :w-cross :style {:color :red}
                                                    :rect {:x 10 :y 20 :width 100 :height 50}}}
                                {:theme nil})
        path (get-in o [:data :path])]
    (testing "one compound path of two lines"
      (is (paper/path? path))
      (is (= 2 (count (paper/children-of path)))))
    (testing "drawn 2px with round caps"
      (let [[_ [_ attrs]] (get-in o [:data :gfx])]
        (is (= 2 (:stroke-width attrs)))
        (is (= "round" (:stroke-linecap attrs)))))))
