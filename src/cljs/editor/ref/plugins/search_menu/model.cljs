(ns editor.ref.plugins.search-menu.model
  "The search menu plugin of the full editor: @ typed after a space or at the
  start of a block, or [[, opens the menu of what the text after it can name;
  the arrow keys and Enter pick from it, Escape closes it. Original:
  editor.ref.plugins.search-menu.model (the search-menu plugin; its trigger
  rules kPd and pPd, main.js:228060-228110)."
  (:require [clojure.string :as str]
            [common.reactions.state.emoji]
            [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [editor.plugin.behavior :as behavior]
            [editor.plugin.hooks :as hooks]
            [editor.ref.plugins.search-menu.state :as state]
            [uni.flow :as flow]))

(def plugin {:id :editor.ref.plugins.search-menu.model/search-menu})

(defn- open? [] (some? (::state/open @flow/app-db)))

(defmethod hooks/on-insert-nodes-at-focus-hook :editor.ref.plugins.search-menu.model/search-menu
  ;; An @ after a space (or a second [) opens the menu on it; typing in an open one narrows it.
  [db _plugin editor-id vk text]
  (let [caret (input/caret db)]
    (cond
      (not (vector? caret)) db
      (::state/open db) (state/refresh db)
      :else
      (let [[id off] caret
            before (subs (nodes/text (input/block-content (input/object db vk editor-id) id)) 0 off)]
        (cond
          (and (= "@" text) (re-find #"(?:^|\s)@$" before))
          (state/open db vk editor-id id (dec off) "@" :mention)
          (and (= ":" text) (re-find #"(?:^|\s):$" before))
          (-> (state/open db vk editor-id id (dec off) ":" :emoji)
              (flow/call-event :common.reactions.state.emoji/load-emojis))
          (and (= "[" text) (str/ends-with? before "[["))
          (state/open db vk editor-id id (- off 2) "[[" :mention)
          :else db)))))

(defmethod hooks/on-selection-changed-hook :editor.ref.plugins.search-menu.model/search-menu
  ;; The caret moved or the text changed under it: the menu narrows or goes.
  [db _plugin editor-id & _]
  (if (= editor-id (:editor-id (::state/open db))) (state/refresh db) db))

(defn- when-open [f]
  (fn [_plugin _ctx ^js e]
    (when (open?)
      (.preventDefault e)
      (f)
      true)))

(defmethod behavior/on-key-down-shared [:editor.ref.plugins.search-menu.model/search-menu "arrowdown"] [p c e]
  ((when-open #(flow/dispatch ::state/move 1)) p c e))
(defmethod behavior/on-key-down-shared [:editor.ref.plugins.search-menu.model/search-menu "arrowup"] [p c e]
  ((when-open #(flow/dispatch ::state/move -1)) p c e))
  ;; (Escape closes the menu in the keyboard plugin, which goes on to let go of the
  ;; editor's focus.)
(defmethod behavior/on-key-down-shared [:editor.ref.plugins.search-menu.model/search-menu "enter"]
  [_ {:keys [caret-after!]} ^js e]
  (when (and (open?) (seq (state/results @flow/app-db)))
    (.preventDefault e)
    (flow/dispatch-sync ::state/choose)
    (caret-after!)
    true))
(defmethod behavior/on-key-down-shared [:editor.ref.plugins.search-menu.model/search-menu "tab"]
  [_ {:keys [caret-after!]} ^js e]
  (when (and (open?) (seq (state/results @flow/app-db)))
    (.preventDefault e)
    (flow/dispatch-sync ::state/choose)
    (caret-after!)
    true))

(defn- close-on-move [_ _ _] (when (open?) (flow/dispatch ::state/close)) nil)
;; Left in the emoji menu does nothing: the menu has the keys (the original's search field).
(defmethod behavior/on-key-down-shared [:editor.ref.plugins.search-menu.model/search-menu "arrowleft"] [p c ^js e]
  (if (= :emoji (:mode (::state/open @flow/app-db)))
    (do (.preventDefault e) true)
    (close-on-move p c e)))
(doseq [k ["arrowright" "home" "end"]]
  (defmethod behavior/on-key-down-shared [:editor.ref.plugins.search-menu.model/search-menu k] [p c e] (close-on-move p c e)))
