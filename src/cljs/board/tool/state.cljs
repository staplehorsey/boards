(ns board.tool.state
  "The active primary tool (sticky note, shape, connector…) and secondary
  tool. Tools are described by `pri-tool`, a multimethod on the tool key
  (a keyword, or a vector whose first element picks the method).
  Original: board.tool.state (main.js:212957-212991, 444744-444840)."
  (:require [board.viewport.main.state]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(defmulti pri-tool
  "{:key :type :icon :tooltip :shortcut …} for a tool key."
  (fn [k] (if (sequential? k) (first k) k)))
(defmethod pri-tool :default [k]
  (js/console.error (str k " must define board.tool.state/pri-tool."))
  {})

(defmulti on-tool-unset
  "Cleanup when a tool of this :type stops being active."
  (fn [_db tool] (:type tool)))
(defmethod on-tool-unset :default [db _] db)

(flow/reg-sub ::active-sec-tool :active-sec-tool)
(flow/reg-sub ::active-sec-tool-type :type [::active-sec-tool])
(flow/reg-sub ::interactive-objects-enabled?
              ;; Original: AMc.
              (fn [tool _] (or (nil? tool) (not (:no-object-select? tool))))
              [::active-pri-tool])
(flow/reg-sub ::active-sec-tool-type? (fn [t type] (= t type)) [::active-sec-tool-type])

(defn select-sec-tool [db tool] (assoc db :active-sec-tool tool))
(defn unselect-sec-tool [db] (dissoc db :active-sec-tool))
(flow/reg-event ::select-sec-tool select-sec-tool)
(flow/reg-event ::unselect-sec-tool unselect-sec-tool)
(flow/reg-event ::set-sec-tool-cursor
                (fn [db type cursor]
                  (if (= type (get-in db [:active-sec-tool :type]))
                    (assoc-in db [:active-sec-tool :cursor] cursor)
                    db)))

(defn active-pri-tool [db] (:active-pri-tool db))
(flow/reg-sub ::active-pri-tool active-pri-tool)
(flow/reg-sub ::active-pri-tool?
              (fn [{:keys [active-pri-tool]} tool] (= (:key tool) (:key active-pri-tool)))
              {:active-pri-tool [::active-pri-tool]})
(flow/reg-sub ::active-connector? (fn [tool] (= :connector (:type tool))) [::active-pri-tool])
(flow/reg-sub ::active-tool
              (fn [{:keys [active-pri-tool active-sec-tool]}] (or active-sec-tool active-pri-tool))
              {:active-pri-tool [::active-pri-tool] :active-sec-tool [::active-sec-tool]})

(flow/reg-sub ::active-freehand-tool?
              ;; Original: zMc.
              ;; A freehand pen is the secondary tool :freehand/pen (marker, lasso...): its namespace.
              (fn [tool] (let [t (:type tool)] (and (keyword? t) (= "freehand" (namespace t)))))
              [::active-tool])

(defn- will-set-tool [db tool]
  (hooks/apply-hooks db ::on-will-set-tool
                     (flow/sub db :board.viewport.main.state/selected-file-viewport-key) tool))

(defn select-pri-tool
  "Makes `tool-key`'s tool active, with `opts` merged into its description."
  [db tool-key & {:as opts}]
  (let [tool (merge (pri-tool tool-key) opts)
        previous (active-pri-tool db)
        db (-> db (will-set-tool tool) unselect-sec-tool (dissoc :tool-cursor))
        db (if (= (:key tool) (:key previous)) (on-tool-unset db previous) db)]
    (assoc db :active-pri-tool tool)))

(defn unset-pri-tool [db]
  (let [previous (active-pri-tool db)]
    (-> db (will-set-tool nil) (dissoc :active-pri-tool) unselect-sec-tool (on-tool-unset previous))))

(defmulti on-tool-unselect
  "Run (for its side effects; the result is dropped, as in the original)
  when the user unselects tool `tool`, e.g. to report an abandoned submenu.
  Original: eNm."
  (fn [_db tool _opts] (:type tool)))
(defmethod on-tool-unselect :default [_ _ _] nil)

(defn unselect-tool
  "Original: WR."
  ([db] (unselect-tool db {}))
  ([db opts]
   (on-tool-unselect db (active-pri-tool db) opts)
   (unset-pri-tool db)))

(flow/reg-event ::select-pri-tool select-pri-tool)
(flow/reg-event ::unset-pri-tool unset-pri-tool)
(flow/reg-event ::unselect-tool unselect-tool)
