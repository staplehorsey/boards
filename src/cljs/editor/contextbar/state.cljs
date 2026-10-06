(ns editor.contextbar.state
  "The editor's own context bar (the selection bar of a doc): who is using
  it and which of its menus is open. Original: editor.contextbar.state."
  (:require [uni.flow :as flow]))

(flow/reg-sub ::current-menu (fn [db] (::current-menu db)))

(flow/reg-sub ::contextbar?
              ;; Whether an editor is showing a context bar of its own. Original: nMh.
              (fn [db] (boolean (seq (::usages db)))))

(defn add-usage
  "A bar is shown for editor `editor-id`. Original: add-usage."
  [db editor-id]
  (update db ::usages (fnil conj #{}) editor-id))

(flow/reg-event ::add-usage add-usage)

(defn remove-usage
  "The bar of `editor-id` goes; its menu with it. Original: remove-usage."
  [db editor-id]
  (-> (update db ::usages (fnil disj #{}) editor-id)
      (dissoc ::current-menu)))

(flow/reg-event ::remove-usage remove-usage)

(defn toggle-current-menu
  "Opens menu `menu`, or closes it when it is the open one. Original:
  toggle-current-menu."
  [db menu]
  (if (= menu (::current-menu db)) (dissoc db ::current-menu) (assoc db ::current-menu menu)))

(flow/reg-event ::toggle-current-menu toggle-current-menu)

(defn close-current-menu
  "Original: close-current-menu."
  [db & _]
  (dissoc db ::current-menu))

(flow/reg-event ::close-current-menu close-current-menu)
