(ns board.toolbar.add-menu.s
  "The All tools menu: every tool's toolbar item, searched by title and tags,
  with parents (Diagram shapes, Wireframe frames) that list their children.
  Original: board.toolbar.add-menu.s (main.js:263693-263760, 469872-469910)
  with the :add-menu pri-tool (main.js:491337)."
  (:require [board.attachment.state :as attachment]
            [board.connector.state]
            [board.flowchart.tools.state :as shape-tools]
            [board.frame.model :as frame-model]
            [board.frame.section.state]
            [board.freehand.state]
            [board.icon.state]
            [board.image.state :as image]
            [board.link.state]
            [board.mindmap.state]
            [board.plan.note.state]
            [board.sequence-diagram.compound.tool]
            [board.sequence-diagram.state]
            [workspace.state.get]
            [board.plan.stack.state]
            [board.plan.task.state]
            [board.timer.state]
            [board.voting.state]
            [board.simple-note.state]
            [board.template.state]
            [board.text.object.state]
            [board.wireframe.frame.state]
            [board.tool.state :as tool]
            [board.viewport.main.state]
            [board.toolbar.mode.state :as mode]
            [board.toolbar.state :as toolbar]
            [board.plan.stack.state]
            [board.plan.task.state]
            [board.wireframe.element.model :as element-model]
            [board.wireframe.element.state]
            [task.features]
            [command.state :as command]
            [common.attachment.features]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :add-menu [k]
  {:key k :type :add-menu :tooltip "All tools" :shortcut ["/"] :icon :add-square-outline-20})

(defmethod toolbar/toolbar-width-for-key [:tool :add-menu] [_] 250)

;; ---------------------------------------------------------------------------
;; The items

(defn- dispatcher [& event] #(apply flow/dispatch event))

;; Original: the toolbar-item methods of each tool (main.js:456009-503414).
(defmethod toolbar/toolbar-item :connector [k]
  (toolbar/tool-item k {:title "Connector" :tags ["line" "arrow"] :add-menu {:weight 500}
                        :on-click (dispatcher :board.connector.state/select-connector-tool)}))

;; Not hidden in a sandbox (the original's :file.state.sandbox/sandbox-edit?): there are no sandboxes here.
(defmethod toolbar/toolbar-item :link [k]
  (toolbar/tool-item k {:title "Link" :tags ["hyperlink" "url"] :add-menu {:weight 530}
                        :on-click (dispatcher :board.link.state/show-add-link)}))

(defmethod toolbar/toolbar-item :simple-note [k]
  (toolbar/tool-item k {:title "Sticky note" :add-menu {:weight 20}
                        :on-click (dispatcher :board.simple-note.state/select-simple-note-tool :visible? true)}))

(defmethod toolbar/toolbar-item :text [k]
  (toolbar/tool-item k {:title "Text" :add-menu {:weight 510}
                        :on-click (dispatcher :board.text.object.state/select-text-tool)}))

(defmethod toolbar/toolbar-item :icon [k]
  (toolbar/tool-item k {:title "Icon" :add-menu {:weight 520}
                        :on-click (dispatcher :board.icon.state/select-icon-tool)}))

(defmethod toolbar/toolbar-item :mindmap [k]
  (toolbar/tool-item k {:title "Mind map" :add-menu {:weight 300} :shortcut-mode #{:flowchart :board}
                        :on-click (dispatcher :board.mindmap.state/select-mindmap-tool)}))

(defmethod toolbar/toolbar-item :section [k]
  (toolbar/tool-item k {:title "Section" :add-menu {:weight 550}
                        :on-click (dispatcher :board.frame.section.state/select-section-tool)}))

(defmethod toolbar/toolbar-item :freehand [k]
  (toolbar/tool-item k {:title "Freehand drawing" :tags ["pen"] :add-menu {:weight 540}
                        :on-click (dispatcher :board.freehand.state/select-freehand-tool)}))

(defmethod toolbar/toolbar-item :add-template [k]
  {:key k :title "Template" :icon :template-20 :add-menu {:weight 560}
   :on-click (dispatcher :board.template.state/open-template-dialog)})

(defn- select-category-fn [k] (dispatcher ::select-category k))

(defmethod toolbar/toolbar-item :shape [k]
  {:key k :title "Diagram shapes" :tags ["flowchart"] :icon :obj-shapes-20 :add-menu {:weight 10 :parent? true}
   :on-click (select-category-fn k)})

(defn- shape-item
  "Original: F2f."
  [shape-type {:keys [add-menu? tooltip shortcut shortcut-mode order tags hide-category?] icon-key :icon}]
  (when-not (false? add-menu?)
    {:category :shape :tags tags :key shape-type :icon icon-key :shortcut shortcut
     :on-click (dispatcher :board.flowchart.tools.state/select-shape-tool shape-type :visible? true)
     :title tooltip :add-menu {:weight (+ 1001 order)} :shortcut-mode (or shortcut-mode #{:flowchart :board})
     :category-name (when-not hide-category? "Diagrams")}))

;; Each shape is an item of its own, under Diagram shapes.
(doseq [[t info] shape-tools/shape-tools
         :let [item (shape-item t info)]
         :when item]
  (defmethod toolbar/toolbar-item t [_] item))

(defmethod toolbar/toolbar-item :frame [k]
  (toolbar/tool-item k {:title "Wireframe frames" :add-menu {:weight 200 :parent? true}
                        :on-click (select-category-fn k)}))

(defn- frame-item
  "Original: Yzf."
  [i {:keys [key name aliases] icon-key :icon}]
  {:key key :title name :category :frame :icon icon-key :tags aliases
   :on-click (dispatcher :board.wireframe.frame.state/select-frame-tool :frame key)
   :add-menu {:weight (+ 2000 i)}})

;; Each frame type is an item of its own, under Wireframe frames.
(doseq [[i f] (map-indexed vector frame-model/picker-frames)
        :let [item (frame-item i f)]]
  (defmethod toolbar/toolbar-item (:key f) [_] item))

(defn- main-viewport-key [] (flow/sub @flow/app-db :board.viewport.main.state/selected-file-viewport-key))

;; File and Video are offered only with attachments enabled
;; (:common.attachment.features/attachments?, a workspace setting).
(defn- attachments? [] (flow/sub @flow/app-db :common.attachment.features/attachments?))

(defmethod toolbar/toolbar-item :attachment [k]
  (when (attachments?)
    (toolbar/tool-item k {:title "File" :add-menu {:weight -500}
                          :tags ["attach" "csv" "doc" "file" "folder" "html" "mp3" "pdf" "ppt" "rtf" "txt" "upload"
                                 "xls" "xml"]
                          :on-click #(attachment/pick-files! (main-viewport-key))})))

(defmethod toolbar/toolbar-item :attachment/video [k]
  (when (attachments?)
    (toolbar/tool-item k {:title "Video" :tags ["movie" "mp4" "mpeg" "video"] :add-menu {:weight -500}
                          :on-click #(attachment/pick-files! (main-viewport-key))})))

(defmethod toolbar/toolbar-item :image [k]
  (toolbar/tool-item k {:title "Image" :tags ["bmp" "gif" "image" "jpeg" "jpg" "photo" "picture" "png"]
                        :add-menu {:weight -500}
                        :on-click #(image/pick-image! (main-viewport-key))}))

;; Voting opens the panel that starts a session (the session itself needs the
;; server, see board.voting.state).
(defmethod toolbar/toolbar-item :voting [k]
  (toolbar/tool-item k {:title "Voting" :icon :thumbs-up-20 :add-menu {:weight -300}
                        :on-click #(flow/dispatch :board.voting.state/open-start-panel)}))

;; Table: its tool is the :table shape's special tool.
(defmethod toolbar/toolbar-item :table [k]
  {:key k :title "Table" :icon :obj-table-20 :shortcut ["E"] :shortcut-mode #{:flowchart :board}
   :tags ["spreadsheet" "grid"]
   :on-click (dispatcher :board.flowchart.tools.state/select-shape-tool :table :visible? true)
   :add-menu {:weight 100}})

;; Components (the wireframe elements) are children of one item.
(defmethod toolbar/toolbar-item :element [k]
  (toolbar/tool-item k {:title "Components" :add-menu {:weight 150 :parent? true}
                        :on-click (select-category-fn k)}))

(defn- element-item
  "Original: the component items of the add menu (with $Se's keywords)."
  [i {:keys [id name icon]}]
  {:key (keyword "element" (clojure.core/name id)) :title name :category :element :icon icon
   :tags (element-model/tags id) :category-name "Wireframes"
   :on-click (dispatcher :board.wireframe.element.state/select-element id :visible? true)
   :add-menu {:weight (+ 1500 i)}})

(doseq [[i e] (map-indexed vector (remove #(#{:divider :annotation :table} (:id %)) element-model/elements))
        :let [item (element-item i e)]]
  (defmethod toolbar/toolbar-item (:key item) [_] item))

;; Cards and card stacks, with the workspace's cards in boards.
(defn- tasks? []
  (when-let [vk (main-viewport-key)]
    (flow/sub @flow/app-db :task.features/tasks-in-boards? (:file-id vk))))

(defmethod toolbar/toolbar-item :task [k]
  (when (tasks?)
    (toolbar/tool-item k {:title "Card" :add-menu {:weight 310} :shortcut-mode #{:tasks}
                          :on-click (dispatcher :board.plan.task.state/select-task-tool :visible? true)})))

(defmethod toolbar/toolbar-item :stack [k]
  (when (tasks?)
    (toolbar/tool-item k {:title "Card stack" :add-menu {:weight 320} :shortcut-mode #{:tasks}
                          :on-click (dispatcher :board.plan.stack.state/select-stack-tool :visible? true)})))

;; Timer: its tool opens the setup panel (board.timer.state). Original: the
;; :timer toolbar-item (main.js:501189).
(defmethod toolbar/toolbar-item :timer [k]
  (toolbar/tool-item k {:title "Timer" :icon :timer-20 :add-menu {:weight -490}
                        :on-click (dispatcher :board.timer.state/select-timer-tool)}))

;; The notes mode's card tool, with the notes feature. Original: the :note
;; toolbar-item (main.js:473083).
(defmethod toolbar/toolbar-item :note [k]
  (when (flow/sub @flow/app-db :task.features/notes-in-boards?)
    (toolbar/tool-item k {:title "Card" :tags ["project"] :add-menu {:weight 410} :shortcut-mode #{:notes :board}
                          :on-click (dispatcher :board.plan.note.state/select-note-tool)})))

;; Sequence diagrams, with the workspace feature. Original: the
;; :sequence-diagram toolbar-item (G1; main.js:503287).
(defmethod toolbar/toolbar-item :sequence-diagram [k]
  (when (flow/sub @flow/app-db :workspace.state.get/feature? :sequence-diagram-objects)
    (toolbar/tool-item k {:title "Sequence diagram" :add-menu {:weight 22}
                          :on-click (dispatcher :board.sequence-diagram.compound.tool/select-sequence-diagram-tool)})))

(defn items
  "Every tool's item with an :add-menu entry, its :add-menu merged in.
  Original: Fzf."
  []
  (->> (keys (dissoc (methods toolbar/toolbar-item) :default))
       (keep toolbar/toolbar-item)
       (filter :add-menu)
       (map #(merge % (:add-menu %)))))

(def ^:private tokens
  "Original: Gzf."
  (memoize (fn [{:keys [title tags]}]
             {:title-tokens (command/search-keywords title)
              :tag-tokens (command/search-keywords (apply str (interpose " " tags)))})))

(defn- matches?
  "Every query word starts some word. Original: zEa."
  [query words]
  (every? (fn [q] (some #(.startsWith % q) words)) query))

;; ---------------------------------------------------------------------------
;; State

(flow/reg-sub ::root ::root)
(flow/reg-sub ::category-query :category-query [::root])
(flow/reg-event ::set-category-query (fn [db k] (assoc-in db [::root :category-query] k)))
(flow/reg-sub ::search-query :search-query [::root])

(defn set-search-query
  "Original: Dzf. (The original also reports the search as a usage event.)"
  [db q]
  (assoc-in db [::root :search-query] q))

(flow/reg-event ::set-search-query set-search-query)

(defn select-category
  "Original: Ezf."
  [db k]
  (-> (assoc-in db [::root :category-query] k) (set-search-query "")))

(flow/reg-event ::select-category select-category)

(defn filtered-items
  "The items in the category, or matching the search, title matches first,
  then by weight and title. Without either, only top-level items.
  Original: Lzf."
  [{:keys [category-query search-query]}]
  (let [query (command/search-keywords search-query)]
    (->> (cond->> (items)
           category-query (filter #(= category-query (:category %)))
           (seq search-query) (keep (fn [item]
                                      (let [{:keys [title-tokens tag-tokens]} (tokens item)]
                                        (when (matches? query (concat title-tokens tag-tokens))
                                          (assoc item :title-matches? (matches? query title-tokens))))))
           (and (not category-query) (empty? search-query)) (filter #(nil? (:category %))))
         (sort-by (juxt (comp not :title-matches?) :weight :title))
         vec)))

;; What the workspace allows, which some items depend on (see toolbar-item):
;; the items are worked out again when it changes.
(flow/reg-sub ::allowed
              (fn [& allowed] (vec allowed))
              [:common.attachment.features/attachments?])

(flow/reg-sub ::filtered-items
              (fn [{:keys [category-query search-query]}]
                (filtered-items {:category-query category-query :search-query search-query}))
              {:category-query [::category-query] :search-query [::search-query] :allowed [::allowed]})
(flow/reg-sub ::no-results? empty? [::filtered-items])

(flow/reg-sub ::overlapping-results
              ;; Items whose titles read the same (shown with their category).
              ;; Original: Nzf.
              (fn [items]
                (set (map :key (mapcat val (filter #(> (count (val %)) 1)
                                                   (group-by #(command/search-keywords (:title %)) items))))))
              [::filtered-items])

(flow/reg-sub ::show-shortcut?
              ;; Original: Pzf.
              (fn [{:keys [toolbar-mode]} k]
                (let [shortcut-mode (:shortcut-mode (toolbar/toolbar-item k))]
                  (or (nil? shortcut-mode) (contains? shortcut-mode toolbar-mode))))
              {:toolbar-mode [::mode/toolbar-mode]})

(flow/reg-sub ::focused-idx
              ;; Original: Szf.
              (fn [{:keys [root filtered-items search-query]}]
                (let [i (:focused-idx root)]
                  (min (if (and i (> i -1)) i (if (empty? search-query) -1 0)) (dec (count filtered-items)))))
              {:root [::root] :filtered-items [::filtered-items] :search-query [::search-query]})

(defn set-focused-idx "Original: Tzf." [db i] (assoc-in db [::root :focused-idx] i))
(flow/reg-event ::set-focused-idx set-focused-idx)

(flow/reg-event ::move-focus
                ;; Original: Uzf.
                (fn [db dir]
                  (let [i (flow/sub db ::focused-idx)
                        last-i (dec (count (flow/sub db ::filtered-items)))]
                    (case dir
                      :up (set-focused-idx db (max (dec i) 0))
                      :down (set-focused-idx db (min (inc i) last-i))))))

(flow/reg-event ::select-focused
                ;; Original: Vzf.
                (fn [db]
                  (when-let [f (:on-click (get (flow/sub db ::filtered-items) (flow/sub db ::focused-idx)))]
                    (f))
                  db))

(defn open-add-menu
  "Original: UYg. (The original also reports the opening as a usage event.)"
  [db & _]
  (-> (tool/select-pri-tool db :add-menu)
      (set-search-query "")
      (assoc-in [::root :category-query] nil)
      (set-focused-idx -1)))

(flow/reg-event ::open-add-menu open-add-menu)
