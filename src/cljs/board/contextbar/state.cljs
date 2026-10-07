(ns board.contextbar.state
  "Which context bar shows for the selection: the selected objects' common
  type (:multi when mixed, :locked when any is locked), or the editing
  object's text bar. Original: main.js:442801-442820."
  (:require [board.contextbar.state.root :as root]
            [board.input.state]
            [board.object.model :as object-model]
            [board.selection.state]
            [items.state]
            [uni.flow :as flow]))

(flow/reg-sub ::root (fn [db _] (root/root db)))
(flow/reg-event ::set-first-edit? root/set-first-edit?)
(flow/reg-sub ::first-edit? (fn [root & _] (:first-edit? root)) [::root])
(flow/reg-sub ::force-suboptions? (fn [root & _] (:force-suboptions? root)) [::root])
(flow/reg-event ::set-force-suboptions? root/set-force-suboptions?)

(defn- single-value
  "The only distinct value of `xs`, else nil. Original: vk."
  [xs]
  (let [x (first xs)] (when (every? #(= x %) (rest xs)) x)))

(def object-type object-model/object-type)

(defmulti input-contextbar
  "The context bar of an object's text input. Original: T9."
  object-type)

(defmethod input-contextbar :default [_] :subopt-text)
;; These keep their own bar while their text is edited.
(doseq [t [:frame :simple-note :mindmap :note :task]]
  (defmethod input-contextbar t [_] nil))

(defn- objects-context
  "Original: BVc."
  [objects]
  (when (seq objects)
    (if (some #(get-in % [:data :locked]) objects)
      :locked
      (single-value (map object-type objects)))))

(flow/reg-sub ::identical-contexts-selected?
              (fn [{:keys [force-suboptions? context-types]} _]
                (when (true? force-suboptions?) (single-value (map input-contextbar context-types))))
              (fn [vk] {:force-suboptions? [::force-suboptions?]
                        :context-types [:board.selection.state/selected-objects vk]}))

(flow/reg-sub ::contextbar-context
              ;; While an object's text is edited, its text bar, except right
              ;; after it was added (first edit). Original: JVc.
              (fn [{:keys [items input-id first-edit? identical-contexts-selected?]} ids _vk]
                (or (when (and input-id (not first-edit?)) (some-> (get items input-id) input-contextbar))
                    identical-contexts-selected?
                    (objects-context (keep items ids))
                    :multi))
              (fn [_ vk] {:first-edit? [::first-edit?]
                          :input-id [:board.input.state/input-object-id vk]
                          :identical-contexts-selected? [::identical-contexts-selected? vk]
                          :items [:items.state/parent-children (:file-id vk)]}))

(flow/reg-sub ::contextbar-object-type
              (fn [items ids _vk] (objects-context (keep items ids)))
              (fn [_ vk] [:items.state/parent-children (:file-id vk)]))
