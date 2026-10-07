(ns board.canvas.drop
  "What is dropped on the board: files and text (read as a paste where they were
  dropped, add-files and the text handlers) and items dragged from the sidebar
  (a link to each, where they were dropped). Original: Ieh's drag handlers weh,
  xeh, yeh, zeh, Aeh, Beh and Ceh (main.js:319677-319722) with psd (the drop's
  data read as a paste), I1f (dropping the dragged items) and ZZe, O1f (their
  place while over the board)."
  (:require [board.attachment.state]
            [board.grid.state]
            [board.link.item :as link-item]
            [board.link.object :as link]
            [board.link.state.add :as link-add]
            [board.placeholder.state :as placeholder]
            [board.state.access]
            [board.undo.state :as undo]
            [common.clipboard.state]
            [items.dnd.state]
            [items.state]
            [board.viewport.state :as viewport]
            [items.dnd.navitem.state :as navitem]
            [items.url]
            [uni.flow :as flow]))

(defn- types [^js e] (some-> (.-dataTransfer e) .-types array-seq set))

(defn- in-editable? [^js e]
  (let [t (.-target e)]
    (boolean (and t (.-closest t) (.closest t "input, textarea, [contenteditable=true]")))))

(defn accepts?
  "Whether a drag of `e` can be dropped on the board: files, text, a page or the
  items dragged from the sidebar, when the board can be edited. Original: weh, xeh."
  [vk ^js e]
  (and (flow/sub @flow/app-db :board.state.access/readwrite? vk)
       (not (in-editable? e))
       (or (some? (flow/sub @flow/app-db ::navitem/drag-state))
           (let [ts (types e)] (some ts ["Files" "text/plain" "text/html"])))))

(defn- snapped
  "Board point `pos` on the grid of the board. Original: where the placeholder is put (X1d)."
  [db vk pos]
  (let [g (flow/sub db :board.grid.state/grid-size vk)
        snap (fn [v] (* g (js/Math.round (/ v g))))]
    {:x (snap (:x pos)) :y (snap (:y pos))}))

(def ^:private card-step "How far under each other the links to dragged items go." 216)

(defn- drop-items
  "A link to each of the dragged items, its corner at `pos`, one under the other. Original: I1f."
  [vk ids pos]
  (let [db @flow/app-db
        pos (snapped db vk pos)]
    (doseq [[i id] (map-indexed vector ids)]
      (let [item (flow/sub db :items.state/item id)
            at {:x (:x pos) :y (+ (:y pos) (* i card-step))}]
        (if-let [object (link-item/object item (:file-id vk) at)]
          (flow/dispatch ::add-item-object vk object)
          (when-let [url (flow/sub db :items.url/labeled-url item)]
            (flow/dispatch ::add-item-link vk url at)))))))

(flow/reg-event ::add-item-link
                (fn [db vk url pos]
                  (-> (link-add/add-link db vk url :pos pos)
                      (undo/reg-checkpoint :operation :undo/add))))

(flow/reg-event ::add-item-object
                (fn [db vk object]
                  (-> (link-add/add-object-link db vk object)
                      (undo/reg-checkpoint :operation :undo/add))))

(defn- preview-object
  "The link card that stands for the dragged items while they are over the board: the card of the first
  (its corner at `pos`), else a link to its address (centered on `pos`). Original: ZZe."
  [db file-id item pos]
  (or (link-item/object item file-id pos)
      (when-let [url (flow/sub db :items.url/labeled-url item)]
        {:item-id (random-uuid) :parent-id file-id :item-type :object
         :data {:object-type :link :link-type :web :url (link/normalize-url url) :enrich-title nil :icon-url nil :v 91
                :rect {:x (- (:x pos) (/ link/icon-size 2)) :y (- (:y pos) (/ link/icon-size 2))
                       :width link/icon-size :height link/icon-size}}})))

(defn show-preview
  "Shows the link card of the first dragged item at board point `pos` (the placeholder, as the
  original's ZZe makes it and O1f moves it)."
  [db {:keys [file-id] :as vk} pos]
  (let [pos (when pos (snapped db vk pos))
        ids (:dragged-item-ids (flow/sub db ::navitem/drag-state))
        item (some->> (first ids) (flow/sub db :items.state/item))
        shown (placeholder/placeholder-object db)]
    (if (and item pos)
      (if-let [object (or (when shown
                            (update-in shown [:data :rect] merge
                                       (if (= :link (get-in shown [:data :object-type]))
                                         (if (link/web-link? shown)
                                           {:x (- (:x pos) (/ link/icon-size 2)) :y (- (:y pos) (/ link/icon-size 2))}
                                           (select-keys pos [:x :y]))
                                         {})))
                          (preview-object db file-id item pos))]
        (placeholder/update-placeholder-object db object :visible? true)
        db)
      db)))

(defn hide-preview [db] (placeholder/update-placeholder-object db nil :visible? false))

(flow/reg-event ::show-preview show-preview)
(flow/reg-event ::hide-preview (fn [db] (hide-preview db)))

(defn on-drag-leave
  "The pointer left the board: the preview goes. Original: Beh."
  [vk ^js e]
  (.preventDefault e)
  (.stopPropagation e)
  (when (flow/sub @flow/app-db ::navitem/drag-state)
    (flow/dispatch ::hide-preview)))

(defn on-drag-over
  "Lets the drop happen, and moves the preview of dragged items. Original: xeh, Aeh."
  [vk ^js e]
  (when (accepts? vk e)
    (.preventDefault e)
    (set! (.. e -dataTransfer -dropEffect) (if (flow/sub @flow/app-db ::navitem/drag-state) "move" "copy"))
    (when (flow/sub @flow/app-db ::navitem/drag-state)
      (flow/dispatch ::show-preview vk (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-clientX e) :y (.-clientY e)})))))

(defn on-drop
  "Adds what was dropped where it was dropped. Original: Ceh."
  [vk ^js e]
  (when (accepts? vk e)
    (.preventDefault e)
    (let [db @flow/app-db
          data (.-dataTransfer e)
          pos (flow/sub db ::viewport/window->board-pos vk {:x (.-clientX e) :y (.-clientY e)})
          ids (:dragged-item-ids (flow/sub db ::navitem/drag-state))]
      (if (seq ids)
        (do (flow/dispatch ::hide-preview)
            (drop-items vk ids pos)
            (flow/dispatch :items.dnd.state/drag-end))
        (let [files (vec (array-seq (.-files data)))
              html (.getData data "text/html")
              text (.getData data "text/plain")]
          (when (or (seq files) (seq html) (seq text))
            (flow/dispatch :common.clipboard.state/handle-paste vk
                           {:files files :pos pos :html html :text text})))))))
