(ns board.canvas.views.contextmenu
  "The board's context menu. Original: context-menu*
  :board.canvas.views.contextmenu/board (main.js:489067) and its parts (ZIg,
  IIg, SOg, POg, QOg, IOg, zOg; main.js:282345-282420, 307450-307524).
  Without edit access a selection's menu is Copy and Copy as… (LIg, NIg).
  The sequence diagram's menu of a selected part (HGg) is `sub-object-menu`.
  Copy link to board position (UIg) writes the view after an @ (items.url.opts).
  Combine as Sequence Diagram (JHg, HHg) is board.sequence-diagram.compound.combine.
  Set as Template Tip (CIg, qVf) is `template-tip-item`, for admins in templates."
  (:require [board.attachment.model :as attachment]
            [items.state.tip :as tip]
            [board.attachment.upload :as upload]
            [board.comment.state]
            [board.mermaid.export :as mermaid]
            [board.print.state :as print-state]
            [board.share.copy-as :as copy-as]
            [app.context-menu.views :as context-menu]
            [board.contextbar.views.controls :as c]
            [board.clipboard.state]
            [board.clipboard.paste]
            [board.connector.state]
            [board.frame.section.state]
            [board.grid.state.snap-objects]
            [board.group.state.upd]
            [board.input.state]
            [board.object.state.align]
            [board.object.state.create]
            [board.object.state.lock :as lock]
            [board.selection.state]
            [board.compound.selection]
            [board.sequence-diagram.compound.combine]
            [board.sequence-diagram.compound.comment.state]
            [board.sequence-diagram.compound.state]
            [board.sequence-diagram.diagram :as diagram]
            [board.undo.state]
            [items.state]
            [items.state.ops]
            [board.state.access]
            [board.table.ops]
            [board.table.select :as table-select]
            [common.table.state.ops]
            [board.viewport.state :as viewport]
            [common.clipboard.state]
            [common.icon :refer [icon]]
            [clojure.string :as str]
            [common.menu :refer [menu-item menu-separator submenu]]
            [items.state.access]
            [reagent.core :as r]
            [red.clipboard :as clipboard]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- notice
  "Original: IOg."
  [& children]
  (into [:div {:class "us-86e79ae0 us-7d0a423a us-bf33847e us-4d52580f us-fee1c6a6 us-22d31bd0 us-b450bb35 us-15489daa us-921d9c17 us-82300c37 us-6cb237f2"}]
        children))

(defn- grant-button
  "Original: zOg."
  [{:keys [class on-click]}]
  [:button {:type :button
            :class (cx "us-86e79ae0 us-65cc9983 us-0874e10e us-095ad1d2 us-18c54492 us-79b3c251 us-50dda559 us-34abd5e5 us-4d52580f us-b9d34e25 us-a5e9ca9a us-b450bb35 us-089367ae us-3965c3a6 us-f24a24a4 us-4afe09e7 us-a065b0d5 us-99f4ec72"
                       class)
            :on-click on-click}
   [icon {:icon :lock-unlocked-20 :class (cx (css :color (v :fg-on-color)) (css :margin-right "4px"))}]
   [:span "Grant clipboard access"]])

(defn- grant-access-notice
  "Original: POg."
  []
  [notice
   [:div "To " (str/join " or " (cond-> [] (not (clipboard/can-write?)) (conj "copy")
                                                (not (clipboard/can-read?)) (conj "paste")))
    ", please enable clipboard access:"]
   [grant-button {:class "us-4504a96e us-211be567 us-96d6d5eb" :on-click clipboard/prompt-read!}]])

(defn- shortcut-notice
  "Original: QOg."
  []
  [notice
   (when-not (clipboard/can-write?)
     [:p "To copy, please use " [c/keys-label [c/mod-key "C"]] " shortcut."])
   (when-not (clipboard/can-read?)
     [:p "To paste, please use " [c/keys-label [c/mod-key "V"]] " shortcut."])])

(defn- clipboard-notice
  "Original: SOg."
  [{:keys [can-paste?]}]
  (let [write @clipboard/write-permission
        read @clipboard/read-permission]
    (cond
      (and (not can-paste?) (= :prompt write)) [grant-access-notice]
      (or (and can-paste? (= :prompt read)) (= :prompt write)) [grant-access-notice]
      (or (and can-paste? (not= :granted read)) (not= :granted write)) [shortcut-notice])))

(defn read-clipboard
  "A promise of the clipboard's {:html :text} (its first item). Original:
  yLd."
  []
  (-> (js/navigator.clipboard.read)
      (.then (fn [items]
               (when-let [^js item (first items)]
                 (let [text-of #(if (some #{%} (.-types item))
                                  (-> (.getType item %) (.then (fn [b] (.text b))))
                                  (js/Promise.resolve nil))]
                   (-> (js/Promise.all #js [(text-of "text/html") (text-of "text/plain")])
                       (.then (fn [[html text]] {:html html :text text})))))))))

(defn- paste-as-options
  "The Paste as submenu's rows. Original: kOg."
  [ctx]
  (let [options (<sub :common.clipboard.state/paste-as-options ctx)]
    (if (seq options)
      (into [:<>]
            (for [{:keys [as title icon]} options]
              ^{:key (str as)}
              [menu-item {:title title :icon icon :on-click #(flow/dispatch :common.clipboard.state/paste-as as ctx)}]))
      [menu-item {:title "No available paste options" :disabled? true}])))

(defn- paste-as-menu
  "Paste as: reads the clipboard when shown, then offers its content in
  other forms. Original: yOg (UNg)."
  [ctx]
  (r/with-let [_ (-> (read-clipboard)
                     (.then #(flow/dispatch :common.clipboard.state/set-clipboard-data %))
                     (.catch (fn [_] nil)))]
    [submenu {:title "Paste as" :icon :paste-as-20 :menu-size :small :menu-layer-id context-menu/layer-id}
     [paste-as-options ctx]]))

(defn- paste-item
  "Pastes what the clipboard holds at `pos`, with the Paste as submenu.
  Original: TIg (zGg)."
  [vk pos]
  [:<>
   [menu-item {:title "Paste" :icon :paste-20 :shortcut [c/mod-key "V"]
              :on-click (fn []
                          (when-not (<sub :board.input.state/input-active?)
                            (-> (read-clipboard)
                                (.then (fn [data]
                                         (when data
                                           (flow/dispatch :common.clipboard.state/handle-paste vk (assoc data :pos pos)))))
                                (.catch (fn [_] nil)))))}]
   [paste-as-menu {:type :board :viewport-key vk :pos pos}]])

(defn- svg-clipboard?
  "Whether the browser can put an SVG on the clipboard. Original: eLd."
  []
  (boolean (and (exists? js/ClipboardItem) (fn? (.-supports js/ClipboardItem))
                (.supports js/ClipboardItem "image/svg+xml"))))

(defn- board-menu
  "The menu on the empty board. Original: ZIg."
  [vk {:keys [left top]}]
  (let [pos (<sub ::viewport/window->board-pos vk {:x left :y top})
        can-paste? (<sub :board.state.access/readwrite? vk)]
    [:<>
     [menu-item {:title "Copy as image" :icon :copy-as-image-20 :on-click #(copy-as/copy-as-image! @flow/app-db vk)
                 :shortcut [c/mod-key c/shift-key "C"]}]
     (when (svg-clipboard?)
       [menu-item {:title "Copy as SVG" :icon :copy-as-svg-20 :on-click #(print-state/copy-as-svg! @flow/app-db vk)}])
     [menu-item {:title "Copy link to board position" :icon :link-to-object-20 :on-click #(flow/dispatch :board.clipboard.state/copy-link-to-position vk)}]
     (when (and can-paste? (clipboard/can-read?)) [paste-item vk pos])
     [menu-separator]
     (when (and (<sub :items.state.access/can-comment? (:file-id vk)) (not (:embed? vk)))
       [menu-item {:title "Add comment" :icon :comment-outline-20
                   :on-click #(flow/dispatch :board.comment.state/add-or-select-comment vk nil pos)
                   :shortcut [c/mod-key c/alt-key "M"]}])
     [menu-separator]
     [menu-item {:title "Zoom in" :icon :zoom-in-20 :shortcut ["="]
                 :on-click #(flow/dispatch ::viewport/zoom-in vk pos)}]
     [menu-item {:title "Zoom out" :icon :zoom-out-20 :shortcut ["-"]
                 :on-click #(flow/dispatch ::viewport/zoom-out vk pos)}]
     [menu-item {:title "Zoom to 100%" :icon :zoom-to-100-20 :shortcut ["0"]
                 :on-click #(flow/dispatch ::viewport/reset-zoom vk pos)}]
     [menu-item {:title "Zoom to content" :icon :zoom-to-content-20 :shortcut ["1"]
                 :on-click #(flow/dispatch ::viewport/zoom-to-content vk)}]
     [clipboard-notice {:can-paste? can-paste?}]]))

;; ---------------------------------------------------------------------------
;; Selected objects

(defn- copy-as-menu
  "Copy as…: the pictures, the Mermaid text and the link. Original: YHg."
  [vk]
  [submenu {:title "Copy as…" :icon :copy-as-20 :menu-size :small :menu-layer-id context-menu/layer-id}
   [menu-item {:title "PNG" :icon :copy-as-image-20 :on-click #(copy-as/copy-as-image! @flow/app-db vk)
               :shortcut [c/mod-key c/shift-key "C"]}]
   [menu-item {:title "PNG with background" :icon :copy-as-image-20
               :on-click #(copy-as/copy-as-image! @flow/app-db vk :transparent? false)}]
   [menu-item {:title "PNG in dark mode" :icon :copy-as-image-20
               :on-click #(copy-as/copy-as-image! @flow/app-db vk :transparent? false :mode :dark)}]
   [menu-item {:title "PNG in light mode" :icon :copy-as-image-20
               :on-click #(copy-as/copy-as-image! @flow/app-db vk :transparent? false :mode :light)}]
   (when (svg-clipboard?)
     [menu-item {:title "SVG" :icon :copy-as-svg-20 :on-click #(print-state/copy-as-svg! @flow/app-db vk)}])
   (when (mermaid/can-export? @flow/app-db vk)
     [menu-item {:title "Mermaid" :icon :copy-as-mermaid-20 :on-click #(mermaid/copy-as-mermaid! @flow/app-db vk)}])
   (when (<sub :board.clipboard.state/can-copy-link-to-object? vk)
     [menu-item {:title "Link to object" :icon :link-to-object-20
                 :on-click #(flow/dispatch-sync :board.clipboard.state/copy-link-to-object vk)
                 :shortcut [c/mod-key c/alt-key c/shift-key "C"]}])])

(defn- read-only-items
  "Copy and Copy as…, all that is left of the selection's menu without edit
  access. Original: $Hg."
  [vk]
  [:<>
   [menu-item {:title "Copy" :icon :copy-20 :on-click #(js/document.execCommand "copy") :shortcut [c/mod-key "C"]}]
   [copy-as-menu vk]])

(defn- copy-items
  "Copy, Copy as…, Cut and Delete. Original: ZHg."
  [vk]
  [:<>
   ;; Original: tGg / yGg, through the window's copy and cut events.
   [menu-item {:title "Copy" :icon :copy-20 :on-click #(js/document.execCommand "copy") :shortcut [c/mod-key "C"]}]
   [copy-as-menu vk]
   [menu-item {:title "Cut" :icon :cut-20 :on-click #(js/document.execCommand "cut") :shortcut [c/mod-key "X"]}]
   [menu-item {:title "Delete" :icon :delete-outline-20 :danger? true :shortcut ["Delete"]
               :on-click (fn []
                           (let [ids (<sub :board.selection.state/selected-object-ids vk)]
                             (flow/dispatch :board.selection.state/delete-selected-objects vk)
                             (flow/dispatch :board.undo.state/reg-checkpoint :selected-object-ids ids :operation :undo/delete)))}]])

(defn- style-items
  "Original: dIg."
  [vk]
  [:<>
   [menu-separator]
   [menu-item {:title "Paste style" :icon :paste-style-20 :disabled? (not (<sub :board.clipboard.state/copied-objects?))
               :on-click #(flow/dispatch :board.clipboard.state/paste-style vk)
               :shortcut [c/mod-key c/alt-key "V"]}]
   [menu-item {:title "Save as default style" :icon :bookmark-outline-20
               :on-click #(flow/dispatch :board.object.state.create/save-default-style-for-selected-objects vk)
               :shortcut [c/mod-key c/shift-key "D"]}]])

(defn- arrange-menu
  "Original: iIg."
  [vk]
  (let [reorder (fn [direction] #(flow/dispatch :board.selection.state/reorder-selected-objects vk direction))]
    [submenu {:title "Arrange" :icon :bring-forward-20 :menu-style {:min-width 240} :menu-size :small
              :menu-layer-id context-menu/layer-id}
     [menu-item {:title "Bring forward" :icon :bring-forward-20 :on-click (reorder :up) :shortcut [c/mod-key "]"]}]
     [menu-item {:title "Bring to front" :icon :bring-to-front-two-tone-20 :on-click (reorder :top) :shortcut ["]"]}]
     [menu-item {:title "Send backward" :icon :send-backward-two-tone-20 :on-click (reorder :down) :shortcut [c/mod-key "["]}]
     [menu-item {:title "Send to back" :icon :send-to-back-two-tone-20 :on-click (reorder :bottom) :shortcut ["["]}]]))

(def ^:private align-options
  "Original: tHg :default (ywm)."
  #{:align-left :align-center :align-right :align-v-top :align-v-center :align-v-bottom :distribute-horiz :distribute-vert})

(defn- align-menu
  "Aligning an object inside its parent. Original: vIg."
  [vk object]
  (let [disabled? #(or (not (align-options %)) (nil? (get-in object [:data :parent-object-id])))
        item (fn [title icon k shortcut]
               [menu-item {:title title :icon icon :disabled? (disabled? k) :shortcut [c/alt-key shortcut]
                           :on-click #(flow/dispatch :board.object.state.align/align-selected-objects vk k)}])]
    [submenu {:title "Align" :icon :obj-align-left-20 :menu-size :small :menu-layer-id context-menu/layer-id}
     (item "Align left" :obj-align-left-20 :align-left "A")
     (item "Center horizontally" :obj-align-center-20 :align-center "H")
     (item "Align right" :obj-align-right-20 :align-right "D")
     (item "Align top" :obj-align-top-20 :align-v-top "W")
     (item "Center vertically" :obj-align-vertical-center-20 :align-v-center "V")
     (item "Align bottom" :obj-align-bottom-20 :align-v-bottom "S")]))

(defn- group-items
  "Original: GIg."
  [vk {:keys [disable-grouping? disable-ungrouping?]}]
  [:<>
   [menu-separator]
   [menu-item {:title "Group" :icon :obj-group-20 :disabled? disable-grouping? :shortcut [c/mod-key "G"]
               :on-click #(flow/dispatch :board.group.state.upd/group-selected-objects vk)}]
   [menu-item {:title "Ungroup" :icon :obj-ungroup-20 :disabled? disable-ungrouping? :shortcut [c/shift-key c/mod-key "G"]
               :on-click #(flow/dispatch :board.group.state.upd/ungroup-selected-objects vk)}]])

(defn- lock-item
  "Original: wIg."
  [vk objects]
  (let [locked? (some #(get-in % [:data :locked]) objects)]
    [:<>
     [menu-separator]
     [menu-item {:title (if locked? "Unlock" "Lock") :icon (if locked? :lock-unlocked-20 :lock-outline-20)
                 :shortcut [c/shift-key "L"]
                 :on-click #(flow/dispatch ::lock/lock-object-ids vk (map :item-id objects) (not locked?))}]]))

(defn- section-item
  "Original: HIg."
  [vk]
  [:<>
   [menu-separator]
   [menu-item {:title "Wrap in section" :icon :section-20
               :on-click #(flow/dispatch :board.frame.section.state/create-section-from-selection vk)}]])

(defn- snap-item
  "Original: yIg."
  [vk ids]
  [:<>
   [menu-separator]
   [menu-item {:title "Snap to grid" :icon :obj-snap-to-grid-20
               :on-click #(flow/dispatch :board.grid.state.snap-objects/snap-objects-to-grid vk ids)}]])

(defn- thumbnail-item
  "Original: BIg."
  [vk item-id]
  (let [board-id (:file-id vk)
        thumbnail? (= item-id (get-in (<sub :items.state/item board-id) [:data :thumbnail-object-id]))]
    [:<>
     [menu-separator]
     [menu-item {:title (if thumbnail? "Remove from board thumbnail" "Set as board thumbnail")
                 :icon (if thumbnail? :thumbnail-remove-20 :thumbnail-set-20)
                 :on-click #(flow/dispatch :items.state.ops/update-item board-id
                                           (fn [board]
                                             (-> (if thumbnail?
                                                   (update board :data dissoc :thumbnail-object-id)
                                                   (assoc-in board [:data :thumbnail-object-id] item-id))
                                                 (assoc-in [:data :version-id] (random-uuid)))))}]]))

(defn- save-as!
  "Downloads `url` as file `name`."
  [url name]
  (let [a (js/document.createElement "a")]
    (set! (.-href a) url)
    (set! (.-download a) (or name "file"))
    (js/document.body.appendChild a)
    (.click a)
    (.remove a)))

(defn- open-items
  "Downloading and opening a file, opening a link, for an attachment or an object
  with an address. Original: aIg."
  [object]
  (if (= :attachment (get-in object [:data :object-type]))
    (let [att (attachment/attachment object)
          ready? (= :completed (:state att))
          id (:attachment-id att)
          with-url (fn [f] (fn [] (-> (upload/download-url id) (.then f) (.catch #(js/console.warn "Could not get the file" %)))))]
      [:<>
       [menu-separator]
       [menu-item {:title "Download file" :icon :download-20 :disabled? (not ready?)
                   :on-click (with-url #(save-as! % (:file-name att)))}]
       [menu-item {:title "Open in new tab" :icon :exit-right-up-20 :disabled? (not ready?)
                   :on-click (with-url #(js/window.open % "_blank" "noopener,noreferrer"))}]])
    (when-let [url (get-in object [:data :url])]
      [:<>
       [menu-separator]
       [menu-item {:title "Open in new tab" :icon :exit-right-up-20
                   :on-click #(js/window.open url "_blank" "noopener,noreferrer")}]])))

(defn- comment-target?
  "Whether comments go on this kind of object. Original: valid-comment-target?."
  [object]
  (not (#{:note :task} (get-in object [:data :object-type]))))

(defn- template-tip-item
  "Marks the object a template tip, or unmarks it, where an admin edits a
  template; a check shows while it is one. Original: CIg (qVf)."
  [vk {:keys [item-id] :as object}]
  (let [file-id (:file-id vk)]
    (when (<sub :items.state.tip/can-set? file-id item-id)
      [menu-item {:title "Set as Template Tip" :icon (when (tip/tip? object) :check-20)
                  :on-click #(flow/dispatch :items.state.tip/toggle-tip file-id item-id)}])))

(defn- object-menu
  "The menu for one selected object. Original: KIg."
  [vk {:keys [item-id] :as object} {:keys [left top]}]
  (let [pos (<sub ::viewport/window->board-pos vk {:x left :y top})]
    [:<>
     [copy-items vk]
     [open-items object]
     (when (comment-target? object)
       [:<>
        [menu-separator]
        [menu-item {:title "Add comment" :icon :comment-outline-20 :shortcut [c/mod-key c/alt-key "M"]
                    :on-click #(flow/dispatch :board.comment.state/add-or-select-comment vk item-id pos)}]])
     [style-items vk]
     [menu-separator]
     [arrange-menu vk]
     [align-menu vk object]
     (when (<sub :board.group.state.upd/group-selected? vk)
       [group-items vk {:disable-grouping? true :disable-ungrouping? false}])
     (when (lock/lockable? object) [lock-item vk [object]])
     [section-item vk]
     [snap-item vk [item-id]]
     [thumbnail-item vk item-id]
     [template-tip-item vk object]]))

(defn table-menu-content
  "The menu of the selected cells `sel` of table `item-id` (`table` as the
  engine takes it), on a board or in a doc: the clipboard (`paste!` pastes),
  and rows and columns to insert beside them; for selected whole columns or
  rows, those to insert and a Remove. Copying, cutting and pasting work on the
  cells themselves (board.table.clipboard). Original: vVi (lVi, uVi)."
  [item-id table sel paste!]
  (let [{:keys [r0 r1 c0 c1]} (table-select/bounds sel)
        insert (fn [event index] #(flow/dispatch event item-id index))]
    ;; 320 wide, like the original's. Original: the wrapper of vVi.
    [:div {:class "us-3a3f5b78"}
     [menu-item {:title "Copy" :icon :copy-20 :on-click #(js/document.execCommand "copy") :shortcut [c/mod-key "C"]}]
     [menu-item {:title "Cut" :icon :cut-20 :on-click #(js/document.execCommand "cut") :shortcut [c/mod-key "X"]}]
     [menu-item {:title "Paste" :icon :paste-20 :shortcut [c/mod-key "V"] :on-click paste!}]
     [menu-separator]
     (case (:kind sel)
       :cols
       (let [{:keys [cols]} (table-select/selected-ids table sel)]
         [:<>
          [menu-item {:title "Insert column left" :icon :table-insert-col-left-20 :on-click (insert :common.table.state.ops/insert-column c0)}]
          [menu-item {:title "Insert column right" :icon :table-insert-col-right-20 :on-click (insert :common.table.state.ops/insert-column (inc c1))}]
          [menu-separator]
          [menu-item {:title (if (< 1 (count cols)) "Remove columns" "Remove column") :icon :delete-outline-20
                      :shortcut [c/mod-key "Delete"]
                      :on-click #(flow/dispatch :common.table.state.ops/delete-selected-columns item-id cols)}]])
       :rows
       (let [{:keys [rows]} (table-select/selected-ids table sel)]
         [:<>
          [menu-item {:title "Insert row above" :icon :table-insert-row-above-20 :on-click (insert :common.table.state.ops/insert-row r0)}]
          [menu-item {:title "Insert row below" :icon :table-insert-row-below-20 :on-click (insert :common.table.state.ops/insert-row (inc r1))}]
          [menu-separator]
          [menu-item {:title (if (< 1 (count rows)) "Remove rows" "Remove row") :icon :delete-outline-20
                      :shortcut [c/mod-key "Delete"]
                      :on-click #(flow/dispatch :common.table.state.ops/delete-selected-rows item-id rows)}]])
       [:<>
        [menu-item {:title "Insert row above" :icon :table-insert-row-above-20 :on-click (insert :common.table.state.ops/insert-row r0)}]
        [menu-item {:title "Insert row below" :icon :table-insert-row-below-20 :on-click (insert :common.table.state.ops/insert-row (inc r1))}]
        [menu-item {:title "Insert column left" :icon :table-insert-col-left-20 :on-click (insert :common.table.state.ops/insert-column c0)}]
        [menu-item {:title "Insert column right" :icon :table-insert-col-right-20 :on-click (insert :common.table.state.ops/insert-column (inc c1))}]])]))

(defn- table-menu
  "The menu of a board table's selected cells."
  [vk {:keys [item-id] :as table} {:keys [left top]} sel]
  (let [pos (<sub ::viewport/window->board-pos vk {:x left :y top})]
    [table-menu-content item-id table sel
     (fn []
       (when-not (<sub :board.input.state/input-active?)
         (-> (read-clipboard)
             (.then (fn [data]
                      (when data
                        (flow/dispatch :common.clipboard.state/handle-paste vk (assoc data :pos pos)))))
             (.catch (fn [_] nil)))))]))

(defn- direction-item [title icon shortcut on-click]
  [menu-item {:title title :icon icon :shortcut shortcut :on-click on-click}])

(defn- sequence-diagram-menu
  "The menu of the selected participant or event of sequence diagram `id`.
  Original: GGg for :sequence-diagram (HEh for a participant, GEh for an
  event, Add or View comment, and Delete)."
  [vk id {:keys [sub-object-type identifier]}]
  (let [object (<sub :items.state/item id)
        arrows {:left [:arrow-left-16 "←"] :right [:arrow-right-16 "→"] :up [:arrow-up-16 "↑"] :down [:arrow-down-16 "↓"]}
        item (fn [title dir modifier on-click]
               (let [[icon arrow] (arrows dir)]
                 [direction-item title icon [modifier arrow] on-click]))
        sub (fn [title & items] (into [submenu {:title title :menu-size :small :menu-layer-id context-menu/layer-id}] items))
        dispatch (fn [event & args] #(apply flow/dispatch event args))]
    [:<>
     (case sub-object-type
       :participant
       (let [left? (some? (diagram/participant-target-index object identifier :left))
             right? (some? (diagram/participant-target-index object identifier :right))]
         [:<>
          [sub "Add participant…"
           [item "Left" :left c/alt-key (dispatch :board.sequence-diagram.compound.state/add-participant-beside vk id identifier :left)]
           [item "Right" :right c/alt-key (dispatch :board.sequence-diagram.compound.state/add-participant-beside vk id identifier :right)]]
          (when (or left? right?)
            [sub "Move participant…"
             (when left? [item "Left" :left c/shift-key (dispatch :board.sequence-diagram.compound.state/move-participant id identifier :left)])
             (when right? [item "Right" :right c/shift-key (dispatch :board.sequence-diagram.compound.state/move-participant id identifier :right)])])])
       :event
       (let [{:keys [can-move-up? can-move-down? can-slide-left? can-slide-right? can-shift-1st-left? can-shift-1st-right?
                     can-shift-2nd-left? can-shift-2nd-right?]} (diagram/can-move object identifier)
             move (fn [dir] (dispatch :board.sequence-diagram.compound.state/move-selected-part id dir))
             shift (fn [which dir] (dispatch :board.sequence-diagram.compound.state/shift-endpoint id identifier which dir))]
         [:<>
          [menu-item {:title "Toggle dashed line" :shortcut ["-"]
                      :on-click (dispatch :board.sequence-diagram.compound.state/toggle-dashed id identifier)}]
          (when (or can-move-up? can-move-down? can-slide-left? can-slide-right?)
            [sub "Move event…"
             (when can-move-up? [item "Up" :up c/shift-key (move :up)])
             (when can-move-down? [item "Down" :down c/shift-key (move :down)])
             (when can-slide-left? [item "Left" :left c/shift-key (move :left)])
             (when can-slide-right? [item "Right" :right c/shift-key (move :right)])])
          (when (or can-shift-1st-left? can-shift-1st-right?)
            [sub "Shift first endpoint…"
             (when can-shift-1st-left? [item "Left" :left c/alt-key (shift :left :left)])
             (when can-shift-1st-right? [item "Right" :right c/alt-key (shift :left :right)])])
          (when (or can-shift-2nd-left? can-shift-2nd-right?)
            [sub "Shift second endpoint…"
             (when can-shift-2nd-left? [item "Left" :left c/mod-key (shift :right :left)])
             (when can-shift-2nd-right? [item "Right" :right c/mod-key (shift :right :right)])])])
       nil)
     [menu-item {:title (if (<sub :board.sequence-diagram.compound.comment.state/sub-object-comment? (:file-id vk) id identifier)
                          "View comment" "Add comment")
                 :icon :comment-outline-20
                 :on-click (dispatch :board.sequence-diagram.compound.comment.state/comment-part vk id identifier)}]
     [menu-item {:title "Delete" :icon :delete-outline-20 :danger? true :shortcut ["Delete"]
                 :on-click (dispatch :board.sequence-diagram.compound.state/delete-part id {:sub-object-type sub-object-type :identifier identifier})}]]))

(defn- objects-menu
  "The menu for several selected objects. Original: MIg."
  [vk objects]
  [:<>
   [copy-items vk]
   [style-items vk]
   [menu-separator]
   [arrange-menu vk]
   (when (<sub :board.sequence-diagram.compound.combine/can-combine-as-sd? vk)
     [:<>
      [menu-separator]
      [menu-item {:title "Combine as Sequence Diagram" :icon :obj-sequence-diagram-20
                  :on-click #(flow/dispatch :board.sequence-diagram.compound.combine/combine-selected-as-sd vk)}]])
   [group-items vk {:disable-grouping? (not (<sub :board.group.state.upd/can-group-selected? vk))
                    :disable-ungrouping? (not (<sub :board.group.state.upd/group-selected? vk))}]
   (when (some lock/lockable? objects) [lock-item vk objects])
   [section-item vk]
   [snap-item vk (map :item-id objects)]])

(defn- anchor-menu
  "The menu of a selected connector anchor: removing it, if a waypoint.
  Original: OIg."
  [vk object {:keys [segment]}]
  [menu-item {:title "Remove anchor" :icon :delete-outline-20 :shortcut ["Double-click"]
              :disabled? (not (number? segment))
              :on-click (fn []
                          (flow/dispatch :board.selection.state/unselect-connector-anchor vk)
                          (flow/dispatch :board.connector.state/remove-connector-segment (:item-id object) segment)
                          (flow/dispatch :board.undo.state/reg-checkpoint :selected-object-ids #{(:item-id object)}
                                         :operation :undo/delete))}])

(defmethod context-menu/context-menu* ::board [{:keys [pos props]}]
  ;; Original: context-menu* ::board (by access and selection size). Without edit
  ;; access a selection's menu is Copy and Copy as… (LIg, NIg).
  (let [vk (:viewport-key props)
        objects (<sub :board.selection.state/selected-objects vk)
        anchor (<sub :board.selection.state/selected-connector-anchor vk)
        writer? (<sub :board.state.access/readwrite? vk)]
    (case (count objects)
      0 [board-menu vk pos]
      (if-not writer?
        [read-only-items vk]
        (if (= 1 (count objects))
          (let [table-sel (<sub :board.table.select/selection vk (:item-id (first objects)))
                sub-object (when (= :sequence-diagram (get-in (first objects) [:data :object-type]))
                             (<sub :board.compound.selection/selected-sub-object (:item-id (first objects))))]
            (cond anchor [anchor-menu vk (first objects) anchor]
                  sub-object [sequence-diagram-menu vk (:item-id (first objects)) sub-object]
                  table-sel [table-menu vk (first objects) pos table-sel]
                  :else [object-menu vk (first objects) pos]))
          [objects-menu vk objects])))))
