(ns board.multiplayer.strokes
  "Others' freehand strokes as they draw them (beyond the original, which
  shows a stroke once it is saved). A stroke being drawn is in its drawer's
  presence (:stroke {:id :kind :color :deco :from :pts}: its last points,
  from index :from, board.freehand.state); here each connection's stroke is
  kept whole, each point timed between the messages that brought it, and
  drawn up to the time the drawer's pointer is drawn at (board.multiplayer.smooth),
  so that the line grows with their cursor. Once the stroke ends it stays until
  the stroke itself (an object with its id) is on the board, then goes.
  board.multiplayer.views draws them."
  (:require ["/geom/unipath.js" :as unipath]
            [board.freehand.model :as model]
            [board.multiplayer.smooth :as smooth]
            [theme.state]
            [uni.flow :as flow]))

(def ^:private keep-ms
  "How long an ended stroke stays when no stroke object comes (it was a lasso, or failed)."
  3000)

;; connection -> #js {:id :board :kind :color :deco :points :times :lastT :ended :endedAt :shown :gfx}
(defonce ^:private strokes (js/Map.))

(defn heard!
  "What `connection`'s presence on `board-id` says of its stroke (nil: none,
  or it ended), stamped `t` by its sender, heard at `at`."
  [connection board-id stroke t at]
  (if (seq (:pts stroke))
    (let [{:keys [id kind color deco from pts]} stroke
          ^js s (or (when-let [^js s (.get strokes connection)] (when (= (.-id s) id) s))
                    (let [s #js {:id id :board board-id :kind (keyword kind) :color (keyword color)
                                 :deco (some-> deco keyword) :points #js [] :times #js []
                                 :lastT nil :ended false :endedAt nil :shown 0 :gfx nil}]
                      (.set strokes connection s)
                      s))
          have (.-length (.-points s))
          ;; The points it doesn't have yet (the messages overlap).
          new (vec (drop (max 0 (- have (or from 0))) pts))
          t (if (number? t) t at)
          prev (or (.-lastT s) (- t 16))
          n (count new)]
      (doseq [[i [x y]] (map-indexed vector new)]
        (.push (.-points s) #js {:x x :y y})
        (.push (.-times s) (+ prev (* (- t prev) (/ (inc i) n)))))
      (set! (.-lastT s) t))
    (when-let [^js s (.get strokes connection)]
      (when-not (.-ended s)
        (set! (.-ended s) true)
        (set! (.-endedAt s) at)))))

(defn forget! [connection] (.delete strokes connection))
(defn forget-all! [] (.clear strokes))

(defn- path-data
  "The SVG attributes of stroke `s`'s first `n` points, drawn as the drawer
  draws its own (board.freehand.model/preview-object-data)."
  [^js s n db]
  (let [pts (.slice (.-points s) 0 n)
        ^js path (unipath/Unipath.fromPoints pts)
        ^js path (if (> n 2) (.smooth path #js {:type "catmull-rom" :from 0}) path)
        theme (flow/sub db :theme.state/theme (.-board s))
        [_ attrs] (:gfx (model/preview-object-data path (.-kind s) (.-color s) (.-deco s) theme))]
    attrs))

(defn current
  "[[connection attrs]] of the strokes to draw at `at` (attrs: the path's SVG
  attributes, nil while nothing is drawn yet), and whether they still change."
  [at]
  (let [db @flow/app-db
        out #js []
        more (volatile! false)]
    (.forEach strokes
              (fn [^js s connection]
                (let [times (.-times s)
                      total (.-length times)
                      upto (smooth/sender-now connection at)
                      n (if (or (nil? upto) (and (.-ended s) (> (- at (.-endedAt s)) 500)))
                          total
                          (loop [n 0] (if (and (< n total) (<= (aget times n) upto)) (recur (inc n)) n)))
                      saved (get-in db [:items (.-board s) :woc :items (uuid (.-id s))])]
                  (cond
                    ;; Ended, and the stroke itself is on the board (or never will be): gone.
                    (and (.-ended s) (or (and saved (some? (get-in saved [:data :gfx])))
                                         (> (- at (.-endedAt s)) keep-ms)))
                    (.delete strokes connection)

                    :else
                    (do (when (not= n (.-shown s))
                          (set! (.-shown s) n)
                          (set! (.-gfx s) (when (pos? n) (path-data s n db))))
                        (when (or (< n total) (.-ended s)) (vreset! more true))
                        (.push out #js [connection (.-gfx s) (str (.-board s))]))))))
    [out @more]))
