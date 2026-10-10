(ns board.video.state
  "Which video attachments have their player shown: a video's play button shows its player over
  it (board.video.views), and the player's close button puts it away. Original: board.video.state
  (root Akk, players c7h, show-player Tdh, hide-player Udh, videos-with-overlays Wdh;
  main.js:319331-319351)."
  (:require [board.attachment.model :as attachment]
            [items.state]
            [uni.flow :as flow]))

(flow/reg-sub ::players (fn [db _] (get-in db [::root :players] #{})))

(defn show-player
  "Shows the player of the video attachment object `id`."
  [db id]
  (update-in db [::root :players] (fnil conj #{}) id))

(flow/reg-event ::show-player show-player)

(defn hide-player
  "Puts the player of `id` away; the video's picture shows again. Original: Udh."
  [db id]
  (update-in db [::root :players] (fnil disj #{}) id))

(flow/reg-event ::hide-player hide-player)

(flow/reg-sub ::videos-with-overlays
              ;; The video attachments of the board whose players are shown. Original: Wdh.
              (fn [{:keys [items players]} _vk]
                (->> (vals items)
                     (filter (fn [o]
                               (and (= :attachment (get-in o [:data :object-type]))
                                    (= :video (attachment/kind (attachment/attachment o)))
                                    (not (get-in o [:data :deleted]))
                                    (contains? players (:item-id o)))))
                     (sort-by (comp str :item-id))))
              (fn [vk] {:items [:items.state/children-of-kind (:file-id vk) :object :attachment] :players [::players]}))
