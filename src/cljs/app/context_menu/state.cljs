(ns app.context-menu.state
  "The open context menu: which menu, where, and its props. Original:
  app.context-menu.state (main.js:208233-208250, 440700-440790)."
  (:require [clojure.set :as set]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(flow/reg-sub ::root (fn [db] (get db ::root)))
(flow/reg-sub ::menu :context-menu [::root])
(flow/reg-sub ::menu-open?
              (fn [menu & {:keys [menu-id uuid]}]
                (boolean (and menu (or (nil? menu-id) (= menu-id (:menu menu))) (or (nil? uuid) (= uuid (:uuid menu))))))
              [::menu])
(flow/reg-sub ::open-menu-uuid :uuid [::menu])

(defn- update-root [db f & args] (apply update db ::root f args))

(defn show-menu
  "Original: Plc."
  [db menu]
  (update-root db assoc :context-menu menu))

(flow/reg-event ::show-menu show-menu)

(defn hide-menu
  "Closes the menu (only the menu `uuid`, if given). Original: ZR."
  ([db] (hide-menu db nil))
  ([db uuid]
   (if (or (nil? uuid) (= uuid (flow/sub db ::open-menu-uuid)))
     (update-root db dissoc :context-menu)
     db)))

(flow/reg-event ::hide-menu hide-menu)

(defn show-context-menu
  "Opens `menu-id` beside `:rect` (or the clicked element) at `:position`,
  else at the rect's corner or the pointer. Original: FEd."
  ([db menu-id] (show-context-menu db menu-id nil nil))
  ([db menu-id props] (show-context-menu db menu-id props nil))
  ([db menu-id props {:keys [bounding-rect page-xy]}]
   (let [{:keys [position vertical-distance horizontal-distance uuid] :or {vertical-distance 0 horizontal-distance 0}} props
         r (or (:rect props) bounding-rect)
         pos (if position
               (case position
                 (:right :top-right) {:left (+ (rect/right r) horizontal-distance) :top (+ (rect/top r) vertical-distance)}
                 (:left :top-left) {:left (+ (rect/left r) horizontal-distance) :top (+ (rect/top r) vertical-distance)}
                 :bottom-left {:right (+ (rect/left r) horizontal-distance) :top (+ (rect/bottom r) vertical-distance)}
                 :bottom-right {:left (+ (rect/left r) horizontal-distance) :top (+ (rect/bottom r) vertical-distance)})
               (set/rename-keys (or (:rect props) page-xy) {:x :left :y :top}))]
     (show-menu db {:menu menu-id :uuid uuid :pos (dissoc pos :width :height) :props props}))))

(flow/reg-event ::show-context-menu show-context-menu)
