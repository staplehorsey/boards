(ns board.comment.discussion
  "The discussion of an item that isn't a board object: its threads one under
  the other, each with its replies and a Reply… box, and Start a new
  thread… below. The page of a task and a doc page have one. Original:
  common.comment.views (m1h the comment editor in its place, v2h the list of
  threads) as the task view and the page's discussion (Umj, Tmj) use them.
  A comment of a discussion is written in place, not in the box of a badge:
  a reply goes to its thread, Edit and Quote reply open their editors under
  the comment, and resolving closes the thread to replies."
  (:require [account.state.user]
            [board.comment.box :as box]
            [board.comment.state :as state]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- prompt
  "A button that opens a box to write in. Original: the editor placeholder button (m1h closed)."
  [text on-click]
  (let [user-id (<sub :account.state.user/user-id)]
    [:div {:class "us-095ad1d2 us-4a125309"}
     [box/avatar user-id]
     [:div {:class "us-687a0a88 us-8a5ccbd4"}
      [:button {:class "us-65cc9983 us-6af6dbd8 us-6de7c6ef us-034b54e1 us-a7f9494e us-3cadfafb us-4286499f us-968353c9 us-5a744908 us-d4360c54"
                :type "button" :on-click on-click}
       text]]]))

(defn- thread
  "One thread: its comments, then a box to reply or the button that opens it."
  [vk root]
  (r/with-let [replying? (r/atom false)]
    (let [id (:item-id root)
          open (<sub ::state/open)
          replies (<sub ::state/replies vk id)
          resolved? (state/resolved? root)
          user-id (<sub :account.state.user/user-id)
          quoting? (and (:reply? open) (= id (:thread-id open)))]
      [:div {:data-wc "discussion-thread" :data-thread-id (str id) :style {:margin-bottom 12}}
       [box/comment-row vk root true resolved? (= (:editing open) id)]
       (for [c replies]
         ^{:key (:item-id c)} [box/comment-row vk c false resolved? (= (:editing open) (:item-id c))])
       (when-not resolved?
         (if (or @replying? quoting?)
           [box/composer {:user-id user-id :placeholder "Reply…" :quote (when quoting? (:quote open))
                          :on-send (fn [text]
                                     (flow/dispatch ::state/reply vk id text)
                                     (reset! replying? false)
                                     (flow/dispatch ::state/cancel))
                          :on-cancel (fn [] (reset! replying? false) (flow/dispatch ::state/cancel))}]
           [prompt "Reply…" #(reset! replying? true)]))])))

(declare threads*)

(defn threads
  "The threads on `attached-to-id` of the board or page `vk`, and the way
  to start another. With :composing? the box for a new thread is open."
  ([vk attached-to-id] (threads vk attached-to-id nil))
  ([vk attached-to-id {:keys [composing?] :as _opts}]
   [threads* vk attached-to-id (boolean composing?)]))

(defn- threads* [vk attached-to-id start-composing?]
  (r/with-let [composing? (r/atom start-composing?)]
    (let [roots (<sub ::state/threads-of (:file-id vk) attached-to-id)
          user-id (<sub :account.state.user/user-id)]
      [:div {:data-wc "discussion"}
       (for [root roots]
         ^{:key (:item-id root)} [thread vk root])
       (if @composing?
         [box/composer {:user-id user-id :placeholder "Start a new thread…"
                        :on-send (fn [text]
                                   (flow/dispatch ::state/comment-on vk attached-to-id text)
                                   (reset! composing? false))
                        :on-cancel #(reset! composing? false)}]
         [prompt "Start a new thread…" #(reset! composing? true)])])))
