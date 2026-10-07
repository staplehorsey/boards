(ns local.windows
  "Several desktop windows on one library (File → New Window). Every window
  holds the whole library and saves it; to keep them the same, each window
  tells the others (a BroadcastChannel) about the items it changes, and
  merges theirs in with live sync's own merge
  (items.realtime.state/apply-remote-items), as a server's changes come in.

  The first window is the main one (no ?window= in its address): only it
  syncs with a server (local.sync), and its tabs are kept apart from the
  others' (desktop.tabs.state)."
  (:require [app.transit :as transit]
            [desktop.window :as window]
            [items.realtime.state :as realtime]
            [items.sync.wire :as wire]
            [uni.flow :as flow]))

(def window-key window/window-key)
(def secondary? window/secondary?)

(defonce ^:private channel (atom nil))
(defonce ^:private applying? (atom false))

(defn- changed-items
  "Items of `new` that aren't (identical to) those of `old`."
  [old new]
  (for [[parent-id root] (:items new)
        :let [children (get-in root [:woc :items])
              old-children (get-in old [:items parent-id :woc :items])]
        :when (not (identical? children old-children))
        [item-id item] children
        :when (and (not (identical? item (get old-children item-id)))
                   (contains? wire/writable-types (:item-type item)))]
    item))

(defn- watch-store! []
  (add-watch flow/app-db ::broadcast
             (fn [_ _ old new]
               (when (and (not @applying?) (not (identical? (:items old) (:items new))))
                 (let [items (vec (changed-items old new))]
                   (when (seq items)
                     (.postMessage ^js @channel (transit/write {:type :items :items items}))))))))

(defn- receive! [^js e]
  (let [{:keys [type items]} (try (transit/read (.-data e)) (catch :default _ nil))]
    ;; A window that just opened may have read the library before this one
    ;; saved its latest changes: it gets all of them.
    (when (= :hello type)
      (.postMessage ^js @channel (transit/write {:type :items :items (vec (changed-items nil @flow/app-db))})))
    (when (and (= :items type) (seq items))
      (reset! applying? true)
      (try
        (flow/dispatch-sync ::realtime/apply-remote-items
                            (into-array (map (fn [item]
                                    (doto (wire/item->wire item)
                                      (aset "stag" nil)
                                      ;; The wire's deletion is a time.
                                      (aset "deleted" (when (:deleted item) (.toISOString (js/Date.))))))
                                  items)))
        (finally (reset! applying? false))))))

(defn install!
  "In the desktop app: shares this window's changes with its other windows."
  []
  (when (and (nil? @channel) (exists? js/BroadcastChannel) (.-boardsDesktop js/window))
    (let [c (js/BroadcastChannel. "boards-library")]
      (reset! channel c)
      (set! (.-onmessage c) receive!)
      (watch-store!)
      (.postMessage c (transit/write {:type :hello})))))
