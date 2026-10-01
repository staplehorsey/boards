(ns common.reactions.state.emoji
  "The emoji set used by reactions and the text editor's emoji search.
  Original: common.reactions.state.emoji (main.js:223833-223905).
  The original loads the emoji data from a lazily loaded module (and adds
  the workspace's custom emojis); the local app has no emoji data yet, so the
  load resolves (after a module-load-like delay) to an empty set, keeping the
  original's event sequence.
  TODO(port): the emoji data module and custom emojis."
  (:require [lazy.state]
            [uni.flow :as flow]))

(flow/reg-sub ::load-state (fn [db _] (get-in db [::root :load-state])))
(flow/reg-sub ::emojis (fn [db _] (get-in db [::root :emojis] {})))

(defn set-load-state
  "Original: nqd."
  [db state]
  (assoc-in db [::root :load-state] state))

(flow/reg-event ::set-load-state set-load-state)

(defn set-emojis
  "Original: sqd (indexes the emojis by id)."
  [db emojis]
  (assoc-in db [::root :emojis] (into {} (map (juxt :id identity)) emojis)))

(flow/reg-event ::set-emojis set-emojis)

(defn load-emojis
  "Starts loading the emojis unless they are loaded or loading. Original: $W.xqd."
  [db]
  (if (get-in db [::root :load-state])
    db
    (do (-> (js/Promise. (fn [resolve] (js/setTimeout #(resolve #js []) 30)))
            (.then (fn [emojis]
                     (flow/dispatch :lazy.state/set-loaded-modules ["emoji"])
                     (flow/dispatch ::set-emojis (js->clj emojis :keywordize-keys true))
                     (flow/dispatch ::set-load-state :success))))
        (assoc-in db [::root :load-state] :loading))))

(flow/reg-event ::load-emojis load-emojis)
