(ns board.icon.state
  "The icon tool: picking an icon in the toolbar's picker makes it the object the tool places.
  Original: vXg, select-icon (O_e) and rerender-icon-objects (yYj; main.js:469688-469746, 259428)."
  (:require [account.userevent.state]
            [board.icon.object :as object]
            [board.movable.state.add :as add]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.toolbar.mode.state]
            [board.tool.state :as tool]
            [board.toolbar.state :as toolbar]
            [icon.state :as icon]
            [items.state :as items]
            [red.hooks :as hooks]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :icon [k]
  {:key k :type :icon :icon :icons-20 :tooltip "Icon" :shortcut ["X"]})

;; Resets the board toolbar's icon picker, then picks the tool. (Its
;; :toolbar-submenu-open usage event goes nowhere locally.)
(flow/reg-event ::select-icon-tool
                (fn [db & _] (tool/select-pri-tool (icon/reset-tool db :icon-picker/board-toolbar) :icon)))

(defmethod toolbar/toolbar-width-for-key [:tool :icon] [_] 212)

;; Original: the :icon on-tool-unselect method (main.js:469708).
(defmethod tool/on-tool-unselect :icon [db _ {:keys [shortcut]}]
  (flow/dispatch :account.userevent.state/track :toolbar-submenu-abandon
                 {:name :icon-menu :context (flow/sub db :board.toolbar.mode.state/toolbar-mode) :shortcut shortcut}))

(def picker-id "The icon tool's picker. Original: JDf." :icon-picker/board-toolbar)

(defn select-icon
  "Picks `icon-name`: the placeholder becomes an icon (in the picker's decoration, with its
  description as a caption if the library has one), shown at once unless `visible?` is false (a
  touch), and the icon is among the recent ones. Original: O_e (the usage event it reports goes
  nowhere locally)."
  [db icon-name visible?]
  (let [deco (flow/sub db ::icon/icon-deco picker-id)
        search (flow/sub db ::icon/search-query picker-id)
        description (flow/sub db ::icon/description icon-name)]
    (-> (add/select-placement-tool
         db :icon :visible? visible? :cursor add/crosshair-cursor :no-object-select? true
         :edit-object (fn [o]
                        (cond-> (object/icon-object-update o {:icon-name icon-name :deco deco :search search})
                          description (-> (assoc-in [:data :content] (add/block description))
                                          (assoc-in [:data :style :font-size] :s)))))
        (icon/add-recent-icons [icon-name]))))

(flow/reg-event ::select-icon select-icon)

(defn- uses-icons?
  "Whether an object draws icons from the library (an :icon-name in its data)."
  [object]
  (letfn [(typed? [o] (some #(some? (:type %)) (vals (get-in o [:data :diagram :participants]))))
          (has? [x]
            (cond (map? x) (or (some? (:icon-name x)) (some has? (vals (dissoc x :gfx :content :hitboxes :path))))
                  (sequential? x) (some has? x)
                  :else false))]
    (boolean (or (has? (:data object))
                 ;; A rating draws star icons.
                 (= :stars (get-in object [:data :slider-type]))
                 ;; (A sequence diagram's participants of a type have its icon.)
                 (typed? object)))))

(defn rerender-icon-objects
  "Draws again the objects with icons, once the icon index has loaded and can say which
  partition each is in. Original: rerender-icon-objects (yYj), a did-load-index hook."
  [db & _]
  (reduce (fn [db o]
            (if (and (= :object (:item-type o)) (or (uses-icons? o) (= :fresh-table (get-in o [:data :object-type]))))
              (upd/update-object-f db (:item-id o)
                                   #(render/render-object % (placeholder/render-context db (:parent-id %))))
              db))
          db (items/all-items db)))

(hooks/add-hook :icon.state/did-load-index-hook ::rerender-icon-objects rerender-icon-objects)
