(ns parity.probe
  "window.__parity: the observation API the differential harness
  (parity/run.mjs) reads from both builds, and the UI fuzzer (parity/fuzz.mjs) reads.
  Enabled with ?parity in the URL, or in a tab the fuzzer marks (see `wanted?`)."
  (:require [board.history.state]
            [board.input.state]
            [board.object.state.transient]
            [board.placeholder.state]
            [board.resize.state]
            [board.selection.state]
            [board.viewport.main.state]
            [clojure.walk]
            [board.viewport.state]
            [items.state :as items]
            [items.state.select]
            [items.url]
            [local.library :as library]
            [page.model :as page-model]
            [uni.flow :as flow]))

(defonce ^:private events #js [])
(defonce ^:private ready (atom false))

(defn mark-ready! [] (reset! ready true))

(defn- bad-number? [x] (or (not (number? x)) (js/isNaN x) (not (js/isFinite x))))

(defn- rect-problem
  "What is wrong with an object's `rect`, or nil."
  [rect]
  (cond (nil? rect) nil
        (some bad-number? (map rect [:x :y :width :height])) (str "non-finite rect " (pr-str rect))
        (or (neg? (:width rect)) (neg? (:height rect))) (str "negative size " (pr-str rect))
        ;; (A line can be flat and an empty text has no width, as in the original.)
        (and (zero? (:width rect)) (zero? (:height rect))) (str "zero-size rect " (pr-str rect))))

(defn- canonical
  "`x` with every map sorted by key: two equal maps print alike whatever order their keys came in."
  [x]
  (clojure.walk/postwalk #(if (map? %) (into (sorted-map-by (fn [a b] (compare (str a) (str b)))) %) %) x))

(defn- digest
  "What of an item must survive a reload: its place and its text, not caches."
  [item]
  (let [data (:data item)]
    (pr-str (canonical [(:item-type item) (str (:parent-id item))
             (or (:title data) (:name data))
             (some-> (:rect data) (update-vals #(if (number? %) (js/Math.round %) %)))
             (:tag data) (:idx data) (:object-type data)
             (when (map? (:nodes data)) (vec (page-model/nodes->tokens (:nodes data))))
             (:content data)]))))

(defn fuzz-state
  "The state the UI fuzzer (parity/fuzz.mjs) checks its invariants against."
  []
  (let [db @flow/app-db
        selected (:items.state.select/selected-item-id db)
        item (items/get-item db selected)
        vks (filter #(= selected (:file-id %)) (:board.viewport.state/all-viewport-keys db))
        stored (items/children db selected)
        render (get-in db [:board.object.state.transient/objects selected])
        objects (for [o (vals stored) :when (and (= :object (:item-type o)) (not (:deleted o)))] o)
        input (:board.input.state/root db)]
    (clj->js
     {:selected (str selected)
      :selectedType (some-> (:item-type item) name)
      ;; Where another browser opens it.
      :url (when item (flow/sub db :items.url/labeled-url item))
      :fileType (some-> (get-in item [:data :file-type]) name)
      :tool (some-> (:active-pri-tool db) :key pr-str)
      :secTool (some-> (:active-sec-tool db) :type pr-str)
      :inputObject (some-> (:input-object-id input) str)
      :inputBoard (some-> input :viewport-key :file-id str)
      ;; The time machine hides the board's editors (the edit stays marked, as in the original).
      :historyMode (boolean (seq (:board.history.state/sessions db)))
      :inputObjectLive (if-let [id (:input-object-id input)]
                         (let [board (get-in input [:viewport-key :file-id])
                               o (or (get-in db [:board.object.state.transient/objects board id]) (items/get-item db id))]
                           (boolean (and o (not (:deleted o)))))
                         true)
      :resizing (let [placeholder (get-in db [:board.placeholder.state/root :placeholder-object :item-id])]
                  ;; The objects drawn as being resized; a placement tool sizes its placeholder
                  ;; while it follows the pointer.
                  (count (remove #(= placeholder (:item-id %)) (flow/sub db :board.resize.state/resizing-objects))))
      :viewports (for [vk vks
                       :let [root (get-in db [:items selected :woc :viewports (:viewport-id vk) :board.selection.state/root])
                             ids (:selected-object-ids root)]]
                   {:id (:viewport-id vk)
                    :selected (map str ids)
                    ;; (An undone creation stays selected, marked deleted, as in the original:
                    ;; board.undo.state/undo. An id nothing knows is stale.)
                    :staleSelected (map str (remove #(or (get render %) (get stored %)) ids))
                    :multiselect (some? (:multiselect-rect root))})
      :objects (count objects)
      :badGeometry (for [o (concat objects (remove :deleted (vals render)))
                         :let [problem (rect-problem (get-in o [:data :rect]))]
                         :when problem]
                     (str (some-> (get-in o [:data :object-type]) name) " " (:item-id o) ": " problem))
      :blocks (when (page-model/page-file? item)
                (for [b (sort-by (comp str :idx :data) (vals stored))
                      :when (and (= :block (:item-type b)) (not (:deleted b)))
                      :let [nodes (get-in b [:data :nodes])]]
                  {:id (str (:item-id b)) :tag (some-> (get-in b [:data :tag]) name) :idx (str (get-in b [:data :idx]))
                   :badKeys (count (remove #(and (string? %) (seq %)) (keys nodes)))
                   :text (apply str (filter string? (page-model/nodes->tokens nodes)))}))
      :digest (into {} (for [i (items/all-items db)
                             :when (and (not (:deleted i)) (not (items/removed? i))
                                        (#{:folder :file :multipage :object :block} (:item-type i)))]
                         [(str (:item-id i)) [(str (:parent-id i)) (digest i)]]))})))

(defn- wanted?
  "?parity in the URL (a parity run, always local), or a page the UI fuzzer
  (parity/fuzz.mjs) drives, which marks its tab: in server mode too, and across
  reloads and the app's own navigation. (A parity run marks its tab too: an item
  opened puts its address in the bar without the ?parity, and a reload is of that.)"
  []
  (let [marked? #(some? (try (.getItem js/sessionStorage %) (catch :default _ nil)))]
    (if (.has (js/URLSearchParams. js/location.search) "parity")
      (do (try (.setItem js/sessionStorage "boards.parity" "1") (catch :default _ nil)) true)
      (or (marked? "boards.parity") (marked? "boards.fuzz")))))

(defn install! []
  (when (wanted?)
    (swap! flow/dispatch-listeners conj
           (fn [id] (.push events (if id (subs (str id) 1) "<anonymous>"))))
    (set! js/window.__parity
          #js {:impl "next"
               :events events
               :take (fn [] (let [taken (.slice events)] (set! (.-length events) 0) taken))
               :ready (fn [] (and @ready (some? (js/document.querySelector "#root > *"))))
               :document (fn [] (clj->js (library/snapshot @flow/app-db 0)))
               :fuzz fuzz-state
               :stateKeys (fn [] (clj->js (map str (keys @flow/app-db))))
               :get (fn [path] (pr-str (get-in @flow/app-db (map keyword path))))
               ;; For the port-only scenarios: the objects of the open board, and an event
               ;; dispatched as the app's own code does (what a server's answer would do).
               :objects (fn []
                          (let [db @flow/app-db
                                board (:items.state.select/selected-item-id db)
                                vk (flow/sub db :board.viewport.main.state/selected-file-viewport-key)]
                            (clj->js (for [o (vals (get-in db [:items board :woc :items]))
                                           :when (= :object (:item-type o))
                                           :let [rect (get-in o [:data :rect])]]
                                       {:id (str (:item-id o)) :board (str board)
                                        :type (some-> (get-in o [:data :object-type]) name)
                                        :rect rect
                                        ;; Where it is on the page.
                                        :window (when (and vk rect) (flow/sub db :board.viewport.state/board->window-rect vk rect))}))))
               :dispatch (fn [event & args]
                           (apply flow/dispatch (keyword event)
                                  (map (fn [a] (clojure.walk/postwalk (fn [x] (cond (and (string? x) (re-matches #"[0-9a-f]{8}-[0-9a-f]{4}-.*" x)) (uuid x)
                                                      (and (string? x) (re-matches #":[a-z][a-z0-9?!-]*" x)) (keyword (subs x 1))
                                                      :else x))
                                                     (js->clj a :keywordize-keys true)))
                                       args)))})))
