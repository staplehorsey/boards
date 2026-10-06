(ns common.clipboard.state
  "Pasting from the system clipboard: the surface under the paste takes the
  clipboard's content through ::paste hooks. Original: common.clipboard.state
  (handle-paste zQ, main.js:224251).
  Paste as offers the read clipboard's content in other forms
  (paste-as-option).
  Images and files from outside the app are handled where they land (board.attachment.state);
  pasted links become link objects with the links port (lane F)."
  (:require [red.hooks :as hooks]
            [uni.flow :as flow]))

(flow/reg-event ::set-clipboard-data
                ;; Original: Frd.
                (fn [db data] (assoc-in db [::root :clipboard] data)))

(flow/reg-sub ::clipboard-data
              ;; Original: Hrd.
              (fn [db _] (get-in db [::root :clipboard])))

(defmulti paste-as-option
  "What clipboard content can be pasted as, by [surface kind]:
  {:title :icon :can-paste-as? (fn [data ctx]) :handler (fn [db data ctx])}.
  Original: xQ."
  identity)

(defmethod paste-as-option :default [_] nil)

(defn- plain-text-option? [{:keys [as]}] (= :plain-text (if (vector? as) (peek as) as)))

(flow/reg-sub ::paste-as-options
              ;; The options for `ctx` ({:type …}), plain text first. Original: lsd.
              (fn [data ctx]
                (when data
                  (let [options (keep (fn [k]
                                        (let [{:keys [can-paste-as?] :as o} (paste-as-option k)]
                                          (when (and can-paste-as? (can-paste-as? data ctx)) (assoc o :as k))))
                                      (sort-by str (keys (dissoc (methods paste-as-option) :default))))]
                    (into (filterv plain-text-option? options) (remove plain-text-option? options)))))
              (fn [& _] [::clipboard-data]))

(flow/reg-event ::paste-as
                ;; Pastes the read clipboard as option `as`. Original: isd.
                (fn [db as ctx]
                  (if-let [handler (:handler (paste-as-option as))]
                    (handler db (get-in db [::root :clipboard]) ctx)
                    db)))

(defmulti paste-handler
  "Pastes `data` into a target that has an :id (the editor); the board's
  hooks are the default. Original: paste-handler (osd)."
  (fn [_db target _data] (:id target)))

(defmethod paste-handler :default [db target data]
  (hooks/apply-hooks db ::paste target data))

(defn handle-paste
  "`data` is the clipboard's {:html :text}; `target` the viewport key of a
  board, or a map with an :id (the editor: :editor-id, :viewport-key and
  the selection). Original: zQ."
  [db target data]
  (paste-handler db target data))

(flow/reg-event ::handle-paste handle-paste)
