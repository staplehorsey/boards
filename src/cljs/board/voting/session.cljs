(ns board.voting.session
  "A voting session on the board: its bar (the running session's controls or
  the results of the one that ended) and the bubbles with the votes on
  objects. Server mode only (board.voting.state). Original: l1g (the vote
  bubbles) and the running session's controls."
  (:require [app.api]
            [board.clipboard.state :as clipboard]
            [board.hover.state]
            [board.selection.state]
            [board.state.access]
            [board.viewport.state]
            [board.voting.gfx :as gfx]
            [board.voting.state :as state]
            [clojure.string :as str]
            [items.state]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- id-of [k] (uuid (name k)))

(defn- votes-shown
  "{object-id count}: the caller's own votes while the session runs, everyone's
  once it has ended."
  [{:keys [running?] :as session}]
  (into {} (map (fn [[k n]] [(id-of k) n])) (if running? (:mine session) (:votes session))))

(flow/reg-sub ::sprite-bubble
              ;; What object `id` wears on its sprite: the caller's own votes while the session
              ;; runs (the hovered object shows the interactive bubble instead), the votes of
              ;; everyone with the most any object got once it has ended. Original: k1g.
              ;; Every object's sprite reads this: it is worked out from the session's own
              ;; subscriptions, not from the db, so a change elsewhere (a pointer move) doesn't
              ;; run it again for every object of the board.
              (fn [{:keys [session readwrite? hover-id dismissed?]} _vk id]
                (when session
                  (let [shown (votes-shown session)
                        n (get shown id 0)]
                    (cond
                      (:running? session)
                      (when (and (pos? n) (or (not readwrite?) (not= id hover-id)))
                        {:count n})

                      (not dismissed?)
                      (when (pos? n) {:count n :max (apply max (vals shown))})))))
              (fn [{:keys [file-id] :as vk} _id]
                {:session [::flow/when-sub [:app.api/server-mode?] [::state/session file-id]]
                 :readwrite? [::flow/when-sub [::state/session file-id] [:board.state.access/readwrite? vk]]
                 :hover-id [::flow/when-sub [::state/session file-id] [:board.hover.state/top-hover-object-id vk]]
                 :dismissed? [::flow/when-sub [::state/session file-id] [::state/dismissed? file-id]]}))

(defn- seconds-left [{:keys [ends-at running?]} now]
  (when (and running? ends-at) (max 0 (js/Math.ceil (/ (- ends-at now) 1000)))))

(defn- clock [s]
  (str (quot s 60) ":" (let [r (rem s 60)] (if (< r 10) (str "0" r) r))))

(defn- bar-button [attrs & children]
  (into [:button (merge {:type :button
                         :style {:font "inherit" :padding "4px 10px" :border-radius "4px" :cursor "pointer"
                                 :border "1px solid rgba(128,128,128,.5)" :background "transparent" :color "inherit"}}
                        attrs)]
        children))

(defn- results [file-id session]
  (let [ranked (->> (votes-shown session)
                    (keep (fn [[id n]]
                            (when-let [o (<sub :items.state/item file-id id)]
                              (when-not (:deleted o)
                                {:id id :votes n :label (clipboard/object-text o)}))))
                    (sort-by (comp - :votes))
                    (take 5))]
    (if (seq ranked)
      (into [:ol {:data-wc :voting-results :style {:margin 0 :padding-left "20px"}}]
            (for [{:keys [id votes label]} ranked]
              ^{:key (str id)}
              [:li (str votes " · " (let [l (str/trim (or label ""))]
                                      (if (str/blank? l) "Untitled" (subs l 0 (min 40 (count l)))))) ]))
      [:div {:data-wc :voting-results} "Nobody voted."])))

(defn- bar-contents [{:keys [file-id] :as vk} {:keys [running? votes-left] :as session}]
  (r/with-let [now (r/atom (js/Date.now))
               tick (js/setInterval #(reset! now (js/Date.now)) 1000)
               refreshed? (atom false)]
    (let [left (seconds-left session @now)
          selected (<sub :board.selection.state/single-selected-object vk)
          writer? (<sub :board.state.access/readwrite? vk)
          can-vote? (and running? selected writer? (not= 0 votes-left) (not= 0 left))]
      (when (and running? (:ends-at session) (> @now (:ends-at session)) (not @refreshed?))
        (reset! refreshed? true)
        (flow/dispatch ::state/load-session file-id))
      [:div {:data-wc :voting-bar :role :status
             :style {:position :absolute :top "64px" :left "50%" :transform "translateX(-50%)" :z-index 20
                     :display :flex :flex-direction :column :gap "8px" :padding "8px 12px"
                     :border-radius "8px" :background "var(--us-bg-raised-fb5336af)" :color "var(--us-fg-base-3a2db074)"
                     :box-shadow "0 2px 12px rgba(0,0,0,.25)" :pointer-events :auto :font-size "14px"}
             :on-mouse-down #(.stopPropagation %)}
       (if running?
         [:div {:style {:display :flex :gap "10px" :align-items :center}}
          [:strong "Voting"]
          [:span {:data-wc :votes-left}
           (if (nil? votes-left) "Unlimited votes" (str votes-left (if (= 1 votes-left) " vote left" " votes left")))]
          (when left [:span {:data-wc :voting-clock} (clock left)])
          (when writer?
            [:<>
             [bar-button {:disabled (not can-vote?) :data-wc :vote
                          :on-click #(flow/dispatch ::state/vote file-id (:item-id selected) 1)} "Vote"]
             [bar-button {:disabled (not (and selected (pos? (get (votes-shown session) (:item-id selected) 0))))
                          :data-wc :unvote
                          :on-click #(flow/dispatch ::state/vote file-id (:item-id selected) -1)} "Take back"]
             [bar-button {:data-wc :end-voting :on-click #(flow/dispatch ::state/end-voting file-id)} "End voting"]])]
         [:<>
          [:div {:style {:display :flex :gap "10px" :align-items :center :justify-content :space-between}}
           [:strong "Voting results"]
           [bar-button {:data-wc :close-results :on-click #(flow/dispatch ::state/dismiss file-id)} "Close"]]
          [results file-id session]])])
    (finally (js/clearInterval tick))))

(defn session-bar
  "The running session's controls, or the results of the one that ended,
  over the board. Only with a server."
  [{:keys [file-id] :as vk}]
  (when (app.api/server-mode?)
    (r/with-let [_ (flow/dispatch ::state/load-session file-id)]
      (let [session (<sub ::state/session file-id)
            dismissed? (<sub ::state/dismissed? file-id)]
        (when (and session (or (:running? session) (not dismissed?)))
          ^{:key (:session-id session)} [bar-contents vk session])))))

(defn- bubble
  "One bubble at the top right corner of an object: its votes, drawn in the
  voting accent. While voting runs, the hovered object's bubble votes when
  clicked and a smaller one beside it takes a vote back."
  [file-id id n object scale {:keys [can-vote? can-unvote? on-enter on-leave]}]
  (let [{:keys [cx cy]} (gfx/bubble-circle object)
        r 17]
    [:g {:transform (str "translate(" cx " " cy ")")}
     [:g (cond-> {:data-wc "vote-bubble"}
           can-vote? (assoc :pointer-events :all :cursor :pointer
                            :on-mouse-enter on-enter :on-mouse-leave on-leave
                            :on-mouse-down #(.stopPropagation %)
                            :on-click (fn [^js e] (.stopPropagation e) (flow/dispatch ::state/vote file-id id 1))))
      [:circle {:r r :fill "#6c4cf0" :stroke "#fff" :stroke-width scale}]
      [:text {:text-anchor :middle :dominant-baseline :central :fill "#fff" :font-weight 600 :pointer-events :none
              :font-size (* 12 scale) :font-family "Dinsical, system-ui, sans-serif"}
       (if (and can-vote? (zero? n)) "+" (str n))]]
     (when can-unvote?
       [:g {:data-wc "vote-bubble-minus" :transform (str "translate(" (- (* 26 scale)) " 0)")
            :pointer-events :all :cursor :pointer
            :on-mouse-enter on-enter :on-mouse-leave on-leave
            :on-mouse-down #(.stopPropagation %)
            :on-click (fn [^js e] (.stopPropagation e) (flow/dispatch ::state/vote file-id id -1))}
        [:circle {:r (* 9 scale) :fill "#fff" :stroke "#6c4cf0" :stroke-width scale}]
        [:text {:text-anchor :middle :dominant-baseline :central :fill "#6c4cf0" :font-weight 700 :pointer-events :none
                :font-size (* 13 scale) :font-family "Dinsical, system-ui, sans-serif"}
         "\u2212"]])]))

(defn bubbles
  "The hovered object's bubble while voting runs, in the board's SVG layer:
  clicking it puts a vote on the object, and a smaller one beside it takes a
  vote back. The votes the objects wear are drawn on their sprites
  (board.voting.gfx). Original: l1g."
  [{:keys [file-id] :as vk}]
  (when (app.api/server-mode?)
    (r/with-let [stuck (r/atom nil)]
      (when-let [session (<sub ::state/session file-id)]
        (when (and (:running? session) (<sub :board.state.access/readwrite? vk))
          (let [scale (<sub :board.viewport.state/zoom vk)
                shown (votes-shown session)
                can-vote? (not= 0 (:votes-left session))
                ;; The bubble stays while the pointer is on it, though it leaves the object.
                id (or (<sub :board.hover.state/top-hover-object-id vk) @stuck)
                o (when id (<sub :items.state/item file-id id))
                n (get shown id 0)]
            (when (and o (not (:deleted o)) (= :object (:item-type o)) (get-in o [:data :rect])
                       (or (pos? n) can-vote?))
              [:g {:data-wc "vote-bubbles" :pointer-events :none}
               ^{:key (str id)}
               [bubble file-id id n o scale
                {:can-vote? can-vote?
                 :can-unvote? (pos? n)
                 :on-enter #(reset! stuck id)
                 :on-leave #(reset! stuck nil)}]])))))))
