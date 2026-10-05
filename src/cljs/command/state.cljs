(ns command.state
  "The command menu: its routes (recent commands, browse all, a category), the
  search and its results, the selected element, and recent commands (kept in
  the user's data). Original: command.state (main.js:234761-234987,
  457483-457544)."
  (:require [account.state.user :as user]
            [app.root.state :as root]
            [clojure.string :as str]
            [command.registry :as registry]
            [command.root]
            [uni.flow :as flow]))

(def menu-id "The cmd menu's root element id. Original: ohe." (str (gensym "cmd-menu")))

(defn- root [db] (:command.root/root db))

;; ---------------------------------------------------------------------------
;; Selection: elements carry data-nav, data-type and data-disabled.

(flow/reg-sub ::selected-element ::selected-element [:command.root/root])
(flow/reg-sub ::selected-element?
              ;; Original: khe.
              (fn [selected k] (when k (= (:nav-key selected) (name k))))
              [::selected-element])

(defn reset-selected-item
  "Original: lhe."
  [db]
  (registry/update-root db dissoc ::selected-element))

(flow/reg-event ::reset-selected-item reset-selected-item)

(flow/reg-sub ::any-enabled-element-selected? (fn [e] (and e (not (:disabled? e)))) [::selected-element])

(defn element-data
  "Original: nhe."
  [^js el]
  (let [d (.-dataset el)]
    {:nav-key (.-nav d) :type (.-type d) :disabled? (= "true" (.-disabled d))}))

(defn- nav-elements
  "The menu's navigable elements, in order. Original: phe."
  []
  (map element-data (array-seq (js/document.querySelectorAll (str "#" menu-id " [data-nav]")))))

(defn- scroll-into-view!
  "Original: qhe."
  [nav-key]
  (when-let [el (js/document.querySelector (str "[data-nav='" nav-key "']"))]
    (.scrollIntoView el #js {:block "nearest"})))

(defn select-element
  "Original: rhe."
  [db element]
  (registry/update-root db assoc ::selected-element element))

(flow/reg-event ::select-element select-element)

(defn- select-step
  "Selects the next enabled element after the selected one in `elements`
  (else the first). Original: she / the."
  [db elements]
  (let [enabled (remove :disabled? elements)
        selected (flow/sub db ::selected-element)]
    (if (empty? enabled)
      db
      (let [next-el (if selected
                      (or (some #(when-not (:disabled? %) %)
                                (rest (drop-while #(not= (:nav-key %) (:nav-key selected)) elements)))
                          (first enabled))
                      (first enabled))]
        (when next-el (scroll-into-view! (:nav-key next-el)))
        (select-element db next-el)))))

(flow/reg-event ::select-next-element (fn [db] (select-step db (nav-elements))))
(flow/reg-event ::select-prev-element (fn [db] (select-step db (reverse (nav-elements)))))

;; ---------------------------------------------------------------------------
;; Routes: a stack (a list, the current route first) of [route-id args].

(flow/reg-sub ::route-stack :route-stack [:command.root/root])

(defn set-route
  "Original: whe."
  [db route]
  (reset-selected-item (registry/update-root db assoc :route-stack (list route))))

(defn push-route
  "Original: xhe."
  [db route]
  (-> db
      (registry/update-root assoc :search-text "")
      (registry/update-root update :route-stack conj route)
      reset-selected-item))

(defn pop-route
  "Original: yhe."
  [db]
  (if (<= (count (flow/sub db ::route-stack)) 1)
    db
    (reset-selected-item (registry/update-root db update :route-stack rest))))

(flow/reg-event ::set-route set-route)
(flow/reg-event ::push-route push-route)
(flow/reg-event ::pop-route pop-route)

(flow/reg-sub ::current-route (fn [root] (first (:route-stack root))) [:command.root/root])
(flow/reg-sub ::current-route-id first [::current-route])
(flow/reg-sub ::current-route-category
              ;; Original: Dhe.
              (fn [[route-id args]] (when (= route-id ::category) (:category-id args)))
              [::current-route])

;; ---------------------------------------------------------------------------
;; Search

(flow/reg-sub ::results :results [:command.root/root])
(flow/reg-sub ::search-text :search-text [:command.root/root])

(def ^:private word-separators #"[\s!-/:-@\[-`{-~‘’“”'\"]+")

(defn- normalize
  "Lower case without diacritics. Original: bVa / wEa."
  [s]
  (str/replace (.normalize (str/lower-case s) "NFD") #"[̀-ͯ]" ""))

(defn search-keywords
  "The words searched for in `text`. Original: $W.cVa (nl)."
  [text]
  (when text
    (not-empty (remove str/blank? (str/split (normalize text) word-separators)))))

(flow/reg-sub ::search-keywords search-keywords [::search-text])

(defn- graphemes [s] (map #(.-segment %) (array-seq (js/Array.from (.segment (js/Intl.Segmenter.) s)))))

(defn keyword-hits
  "Where each keyword starts a word of `text`, or nil unless every keyword
  does. Original: $W.dVa."
  [text keywords]
  (let [chars (vec (graphemes text))
        [hits remaining _]
        (reduce (fn [[hits remaining pos :as acc] word]
                  (let [w (normalize (str/replace word word-separators ""))
                        kw (some #(when (str/starts-with? w %) %) keywords)]
                    (if-not kw
                      acc
                      (let [word-chars (vec (graphemes word))
                            n (count word-chars)
                            start (loop [i pos]
                                    (cond (> (+ i n) (count chars)) nil
                                          (= word-chars (subvec chars i (+ i n))) i
                                          :else (recur (inc i))))]
                        (if start
                          [(conj hits {:start start :end (+ start (count (graphemes kw))) :word word :keyword kw})
                           (disj remaining kw)
                           (+ start n)]
                          acc)))))
                [[] (set keywords) 0]
                (str/split text word-separators))]
    (when (empty? remaining) hits)))

(defn- match
  "A searchable item's result, when its title (or an alias) has every keyword.
  Original: Hhe."
  [item keywords]
  (let [title (:title item)
        hits (some-> title (keyword-hits keywords) not-empty)]
    (when (or (empty? keywords) (seq hits) (some #(seq (keyword-hits % keywords)) (:aliases item)))
      [{:id (:id item) :item item :text title :hits hits}])))

(defn- in-route-category?
  "Original: Mhe."
  [item category-id]
  (or (nil? category-id) (contains? (get registry/category-and-descendants category-id) (:category item))))

(flow/reg-sub ::searchable-items
              ;; The shown commands and the categories, within the current
              ;; route's category. Original: Qhe.
              (fn [{:keys [all-commands all-categories current-route-category]}]
                (concat (remove :hidden? (filter #(in-route-category? % current-route-category) (vals all-commands)))
                        (filter #(in-route-category? % current-route-category)
                                (map (fn [{:keys [id title icon parent]}]
                                       {:id id :type :category :title title :icon icon :category parent})
                                     (vals all-categories)))))
              {:all-commands [::registry/commands]
               :all-categories [::registry/all-categories]
               :current-route-category [::current-route-category]})

(defn- result-order
  "Original: Ihe."
  [{:keys [hits item]}]
  [0 (:start (first hits)) (get registry/command-order (:id item) 999)])

(defn- compare-vectors
  "Original: eAc."
  [a b]
  (let [n (count a) m (count b)]
    (if (= n m)
      (compare a b)
      (let [k (min n m) a' (subvec a 0 k) b' (subvec b 0 k)]
        (if (= a' b') (compare n m) (compare a' b'))))))

(defn- finish-search
  "Original: Khe with Jhe."
  [db pending]
  (let [results-filter (:results-filter (root db))
        db (-> (registry/update-root db assoc :results (filterv results-filter pending)
                                     :pending-local-results nil :searching? false :search-id nil)
               (registry/update-root update :results #(vec (sort-by result-order compare-vectors %))))
        first-item (:item (first (flow/sub db ::results)))]
    (if (and first-item (not (str/blank? (flow/sub db ::search-text))))
      (select-element db {:nav-key (name (:id first-item))
                          :type (if (= :category (:type first-item)) "category" "command")})
      (reset-selected-item db))))

(defn search-locally
  "Matches `items` against `keywords` (the original spreads this over several
  events when it runs long). Original: Rhe."
  [db text keywords items]
  (if (not= text (flow/sub db ::search-text))
    db
    (let [{:keys [max-results results-filter]} (root db)]
      (loop [items items pending []]
        (if (or (empty? items) (and max-results (>= (count pending) max-results)))
          (finish-search db pending)
          (recur (rest items) (into pending (filter (or results-filter identity)) (match (first items) keywords))))))))

(flow/reg-event ::search-locally search-locally)

(defn search
  "Original: She."
  [db text]
  (let [items (flow/sub db ::searchable-items)]
    (search-locally (registry/update-root db assoc :search-text text :results [] :pending-local-results []
                                          :searching? true :search-id (random-uuid))
                    text (search-keywords text) items)))

(flow/reg-event ::search search)

(defn init-search
  "Original: The."
  [db {:keys [max-results search-text] :or {max-results 50 search-text ""}}]
  (registry/update-root db assoc :max-results max-results :results nil
                        :results-filter (fn [{:keys [item]}] (not (:disabled? item)))
                        :search-text search-text :searching? (not (str/blank? search-text))))

(flow/reg-event ::init-search init-search)

;; ---------------------------------------------------------------------------
;; Recent commands

(def ^:private recent-path "Original: Uhe." [:recent-commands])

(flow/reg-sub ::recent-command-ids (fn [user] (user/user-data user recent-path)) [::user/user])

(flow/reg-sub ::recent-command-ids-filtered
              ;; The recent commands that are registered, enabled and shown.
              ;; Original: Whe.
              (fn [{:keys [user all-commands]}]
                (reduce (fn [ids id]
                          (let [cmd (get all-commands id)]
                            (if (and cmd (not (:disabled? cmd)) (not (:hidden? cmd))) (conj ids id) ids)))
                        [] (user/user-data user recent-path)))
              {:user [::user/user] :all-commands [::registry/commands]})

(defn store-recent-command
  "Keeps the three latest commands. Original: Xhe."
  [db id]
  (user/update-user-data db recent-path (vec (take 3 (distinct (cons id (flow/sub db ::recent-command-ids)))))))

(flow/reg-event ::store-recent-command store-recent-command)

;; ---------------------------------------------------------------------------
;; Opening and running

(defn open-cmd-menu
  "Original: $he."
  [db]
  (-> (registry/update-root db dissoc ::selected-element :route-stack :search-text :results :pending-local-results
                            :searching? :search-id :max-results :results-filter)
      (set-route [::recent-commands])
      reset-selected-item
      (init-search {:max-results 50})
      (root/push-modal ::cmd-menu)))

(defn close-cmd-menu
  "Original: aie."
  [db]
  (root/close-modal db ::cmd-menu))

(flow/reg-event ::open-cmd-menu open-cmd-menu)
(flow/reg-event ::close-cmd-menu close-cmd-menu)

(defn dispatch-command-event
  "Runs a command's :on-invoke-event. Original: bie."
  [db id]
  (let [{:keys [disabled? on-invoke-fn on-invoke-event] :as cmd} (flow/sub db ::registry/command id)]
    (cond
      on-invoke-fn (do (js/console.error "Command has on-invoke-fn which needs to be called from event handler in case the function is trying to flush the queue. " id)
                       db)
      disabled? (do (js/console.warn "Command is disabled, cannot dispatch:" id) db)
      on-invoke-event (apply flow/dispatch-next (close-cmd-menu (store-recent-command db id)) on-invoke-event)
      :else (do (js/console.warn "Command has no handler:" (:id cmd)) db))))

(flow/reg-event ::dispatch-command-event dispatch-command-event)

(flow/reg-event ::store-recent-and-close (fn [db id] (close-cmd-menu (store-recent-command db id))))

(defn invoke-command!
  "Runs command `id` from the menu. Original: die."
  [id]
  (let [{:keys [disabled? on-invoke-fn] :as cmd} (flow/sub @flow/app-db ::registry/command id)]
    (cond
      disabled? (js/console.warn "Command is disabled, cannot dispatch:" id)
      on-invoke-fn (do (flow/dispatch ::store-recent-and-close id)
                       (try (on-invoke-fn)
                            (catch :default e (js/console.error "Command function error:" (:id cmd) e))))
      :else (flow/dispatch ::dispatch-command-event id))))

(flow/reg-event ::start-browse (fn [db] (push-route db [::browse-all])))

(flow/reg-sub ::show-browse-shortcut?
              ;; Original: iie.
              (fn [{:keys [current-route selected-element search-text]}]
                (and (= (first current-route) ::recent-commands) (nil? selected-element) (str/blank? search-text)))
              {:current-route [::current-route] :selected-element [::selected-element] :search-text [::search-text]})

(flow/reg-sub ::show-back? (fn [stack] (> (count stack) 1)) [::route-stack])
