(ns board.attachment.state
  "File uploads to a board: the File and Video tools open the board's hidden
  file input, and the picked (dropped or pasted) files become :attachment
  objects: a picture for an image, a card for any other file. Original:
  board.attachment.state (the :attachment and :attachment/video pri-tools,
  main.js:469223-469228; add-file gVe, add-files hVe, insert-attachment-object
  bVe, replace-attachment-object cVe, update-attachment-object dVe,
  delete-attachment-object eVe; main.js:257368-257560) and vRg / uRg
  (main.js:310716-310729).
  An object is inserted once its thumbnail is stored and its upload is
  initiated (state :initiated); it is :completed when the file is stored."
  (:require [app.snackbar.state :as snackbar]
                        [board.attachment.model :as model]
            [board.attachment.canvas]
            [board.attachment.render]
            [board.attachment.upload :as upload]
            [common.attachment.state :as upload-state]
            [common.clipboard.state]
            [board.movable.state.add :as add]
            [board.object.render :as render]
            [board.object.state.add :as object-add]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.undo.state :as undo]
            [board.state.access]
            [board.undo.track.state :as track]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [items.model]
            [items.state :as items]
            [red.hooks :as hooks]
            [app.transit :as transit]
            [uni.flow :as flow]
            [workspace.state.get]))

(defmethod tool/pri-tool :attachment [k]
  {:key k :type :attachment :icon :paperclip-20 :cursor add/crosshair-cursor :tooltip "File"})

(defmethod tool/pri-tool :attachment/video [k]
  {:key k :type :attachment/video :icon :obj-video-20 :cursor add/crosshair-cursor :tooltip "Video"})

(defonce ^{:doc "The object whose file the next pick replaces, if any. Original: tRg."}
  replace-target (atom nil))

(defn open-file-input!
  "Clicks viewport `vk`'s hidden file input of `kind` (:file or :image); with
  `object-id`, the picked file replaces that object's. Original: uRg."
  ([vk kind] (open-file-input! vk kind nil))
  ([{:keys [file-id]} kind object-id]
   (reset! replace-target object-id)
   (some-> (js/document.getElementById (str "upload-" (name kind) "-" (items.model/short-id file-id))) .click)))

(defn pick-files!
  "Opens the file picker, then leaves the active tool. Original: vRg. (Its
  :toolbar-item-select usage event goes nowhere locally.)"
  [vk & {:keys [type] :or {type :file}}]
  (open-file-input! vk type)
  (flow/dispatch :board.tool.state/unset-pri-tool))

;; ---------------------------------------------------------------------------
;; The object

(def ^:private gap "Between files added together. Original: YUe." 8)

(defn- natural-size
  "How big a new attachment is: a picture as it is, any other file a card.
  Original: VUe."
  [attachment]
  (or (when (contains? #{:video :image} (model/kind attachment)) (model/natural-size attachment))
      {:width 400 :height 56}))

(defn- placed
  "`size` at a spot: centred on `center`, else with its top left at `pos`;
  scaled down to `max-width` if need be. Original: WUe."
  [{:keys [width height]} {:keys [center pos max-width]}]
  (let [scale (if (and max-width (pos? width)) (min 1 (/ max-width width)) 1)
        w (* width scale)
        h (* height scale)]
    {:x (if center (- (:x center) (/ w 2)) (:x pos))
     :y (if center (- (:y center) (/ h 2)) (:y pos))
     :width w :height h}))

(defn- clear-of-siblings
  "`r` moved down below the objects of the same pick that it overlaps, up to
  20 times. Original: YUe."
  [items r sibling-ids]
  (loop [r r n 20]
    (if (zero? n)
      r
      (if-let [hit (some #(let [o (get items %)]
                            (when (and o (not (:deleted o)) (rect/intersects? r (get-in o [:data :rect]))) o))
                         sibling-ids)]
        (recur (assoc r :y (+ gap (rect/bottom (get-in hit [:data :rect])))) (dec n))
        r))))

(defn- new-object
  "Original: bVe's object (UUe with the attachment)."
  [board-id object-id attachment rect]
  {:item-id object-id :parent-id board-id :item-type :object
   :data (cond-> {:object-type :attachment :attachment attachment :rect rect :v 91}
           (contains? #{:video :image} (model/kind attachment))
           (assoc :size (select-keys rect [:width :height]) :text-anchor nil :text-rect nil :hitboxes nil :ref-item-deps nil))})

(defn insert-attachment-object
  "Adds the object of a file whose upload is under way, and selects it
  (together with the others picked at once when :multiselect?). Original: bVe."
  [db {:keys [viewport-key object-id attachment new-attachment-ids multiselect? merge-key] :as opts}]
  (let [board-id (:file-id viewport-key)
        items (get-in db [:items board-id :woc :items])
        rect (placed (natural-size attachment) opts)
        rect (if (and (seq new-attachment-ids) (not= object-id (first new-attachment-ids)))
               (clear-of-siblings items rect (remove #{object-id} new-attachment-ids))
               rect)
        db (object-add/add-object db (new-object board-id object-id attachment rect))]
    (-> (selection/select-object db viewport-key (get-in db [:items board-id :woc :items object-id])
                                 :multiselect? multiselect?)
        (undo/reg-checkpoint :merge-key merge-key))))

(flow/reg-event ::insert-attachment-object insert-attachment-object)

(defn- rerender [db object]
  (render/render-object object (placeholder/render-context db (:parent-id object))))

(defn update-attachment-object
  "Changes the attachment of object `object-id` (its upload moved on), not as
  a step of its own. Original: dVe."
  [db object-id attachment]
  (if-let [object (items/get-item db object-id)]
    (binding [track/*tracking?* false]
      (upd/update-object db (rerender db (assoc-in object [:data :attachment] attachment))))
    db))

(flow/reg-event ::update-attachment-object update-attachment-object)

(defn delete-attachment-object
  "Removes the object of an upload that failed, not as a step of its own.
  Original: eVe."
  [db object-id]
  (if-let [object (items/get-item db object-id)]
    (binding [track/*tracking?* false]
      (upd/update-object db (assoc object :deleted (transit/now))))
    db))

(flow/reg-event ::delete-attachment-object delete-attachment-object)

(defn- fitted-size
  "The size of an object whose file was replaced: a picture fits inside the
  old rect, any other file takes its natural size; either keeps the centre.
  Original: XUe."
  [rect attachment]
  (let [{:keys [width height]} (natural-size attachment)]
    (if (= :image (model/kind attachment))
      (let [scale (min (/ (:width rect) width) (/ (:height rect) height))]
        (placed {:width (* scale width) :height (* scale height)} {:center (rect/center rect)}))
      (placed {:width width :height height} {:center (rect/center rect)}))))

(defn replace-attachment-object
  "Gives object `object-id` another file: its attachment, and the size of it.
  Original: cVe."
  [db {:keys [object-id attachment viewport-key]}]
  (if-let [object (items/get-item db object-id)]
    (let [rect (fitted-size (get-in object [:data :rect]) attachment)
          object (-> object
                     (assoc-in [:data :attachment] attachment)
                     (assoc-in [:data :rect] rect)
                     (update :data dissoc :size))
          object (cond-> object
                   (contains? #{:video :image} (model/kind attachment))
                   (assoc-in [:data :size] (select-keys rect [:width :height])))
          db (upd/update-object db (rerender db object))]
      (-> (selection/select-object db viewport-key (items/get-item db object-id))
          (undo/reg-checkpoint)))
    db))

(flow/reg-event ::replace-attachment-object replace-attachment-object)

;; ---------------------------------------------------------------------------
;; Adding files

(defn- notify!
  "Tells the person an upload failed. Original: $W.FQ (Fud's messages)."
  [code file]
  (let [name (or (not-empty (.-name ^js file)) "File")
        limit-mib #(get-in (flow/sub @flow/app-db :workspace.state.get/active-workspace) [:plan-features :attachment-size-limit])]
    (flow/dispatch
     :app.snackbar.state/show-error
     (case code
       :image-dimension-limit {:title "Image exceeds maximum dimensions"
                               :description (str "Images up to " upload/max-image-side "px per side are supported")}
       :banned {:title (str "." (model/file-extension (.-name ^js file)) " files are not allowed")}
       :attachment-size-limit {:title (str "File is over " (model/size-text (* (or (limit-mib) 64) 1024 1024)))}
       :attachment-storage-limit {:title "Storage limit exceeded"}
       {:title (str name " could not be uploaded")
        :description (if (number? code) "A network error occurred" "An unknown error occurred")}))))

(defn- fail! [code file object-id]
  (when object-id (flow/dispatch ::delete-attachment-object object-id))
  (notify! code file))

(defn- size-limit-bytes [db]
  (when-let [mib (get-in (flow/sub db :workspace.state.get/active-workspace) [:plan-features :attachment-size-limit])]
    (when (number? mib) (* mib 1024 1024))))

(defn upload-file!
  "Reads `file`, stores its thumbnail, starts its upload, then stores the
  file and completes it. `on-initiated` gets the attachment (:initiated) once
  it has started, `on-completed` the same when the file is stored, and
  `on-failed` the code of what went wrong. Original: $W.uwd (with the
  :on-ready, :on-progress and :on-error callbacks gVe gives it)."
  [^js file {:keys [on-initiated on-completed on-failed]}]
  (let [type (model/mime-type-of file)
        kind (model/mime-info type :category)
        attachment-id (random-uuid)
        info (case kind
               :image (upload/image-info file)
               :video (upload/video-info file)
               (js/Promise.resolve nil))]
    (flow/dispatch ::upload-state/upload-attachment attachment-id)
    (-> info
        (.then (fn [info]
                 (-> (if-let [thumbnail (:thumbnail info)] (upload/upload-thumbnail! thumbnail) (js/Promise.resolve nil))
                     (.then (fn [thumbnail-url] [info thumbnail-url])))))
        (.then (fn [[info thumbnail-url]]
                 (-> (upload/initiate! file attachment-id)
                     (.then (fn [{:keys [parts]}]
                              (let [attachment (cond-> {:attachment-id attachment-id
                                                        :file-name (.-name file)
                                                        :file-size (.-size file)
                                                        :mime-type type
                                                        :state :initiated
                                                        :metadata (when info
                                                                    (cond-> {:natural-size (:natural-size info)}
                                                                      (contains? info :transparent?) (assoc :transparent? (:transparent? info))
                                                                      thumbnail-url (assoc :thumbnail-url thumbnail-url)))})]
                                (when on-initiated (on-initiated attachment))
                                (-> (upload/upload-parts! file parts #(flow/dispatch ::upload-state/notify-progress attachment-id %))
                                    (.then #(upload/complete! attachment-id))
                                    (.then (fn [_]
                                             (when on-completed (on-completed (assoc attachment :state :completed)))
                                             (flow/dispatch ::upload-state/finish-upload attachment-id))))))))))
        (.catch (fn [e]
                  (js/console.warn "Upload failed" e)
                  (flow/dispatch ::upload-state/finish-upload attachment-id)
                  (when on-failed (on-failed (upload/error-code e))))))))

(defn- upload!
  "Uploads `file` and adds its object (:initiated) once it has started; the
  object is :completed when the file is stored. Original: $W.uwd as gVe uses it."
  [^js file {:keys [object-id replace? viewport-key] :as opts}]
  (let [inserted? (volatile! false)]
    (upload-file! file
                  {:on-initiated (fn [attachment]
                                   (if replace?
                                     (flow/dispatch ::replace-attachment-object
                                                    {:object-id object-id :attachment attachment :viewport-key viewport-key})
                                     (flow/dispatch ::insert-attachment-object (-> opts (dissoc :file) (assoc :attachment attachment))))
                                   (vreset! inserted? true))
                   :on-completed #(flow/dispatch ::update-attachment-object object-id %)
                   :on-failed (fn [code] (fail! code file (when (and @inserted? (not replace?)) object-id)))})))

(defn add-file
  "Adds one picked file to the board: as a new object, or (with :object-id of
  an object) in place of that object's file. Original: gVe."
  [db {:keys [file object-id new-attachment-id viewport-key] :as opts}]
  (let [type (model/mime-type-of file)
        limit (size-limit-bytes db)]
    (cond
      (model/mime-info type :banned?) (do (notify! :banned file) db)
      (and limit (> (.-size ^js file) limit)) (do (notify! :attachment-size-limit file) db)
      :else
      (do (upload! file (cond-> (assoc opts :viewport-key viewport-key)
                          object-id (assoc :replace? true)
                          (nil? object-id) (assoc :object-id (or new-attachment-id (random-uuid)))))
          db))))

(flow/reg-event ::add-file add-file)

(defn add-files
  "Adds the picked `files` together, one after the other down the board, and
  selects them all. Original: hVe."
  [db {:keys [files] :as opts}]
  (let [ids (mapv (fn [_] (random-uuid)) files)]
    (reduce (fn [db [id file]]
              (add-file db (assoc opts :file file :multiselect? true :new-attachment-id id :new-attachment-ids ids)))
            db (map vector ids files))))

(flow/reg-event ::add-files add-files)

(defn add-picked-files
  "What the file inputs do with the files picked: one file is added at the
  middle of the view (or replaces the file of the object the pick was for),
  several are added together. Original: yRg's change handler."
  [vk files]
  (let [files (vec files)
        center (flow/sub @flow/app-db ::viewport/visible-canvas-center vk)
        target @replace-target]
    (reset! replace-target nil)
    (if (= 1 (count files))
      (flow/dispatch ::add-file {:pos center :file (first files) :object-id target :viewport-key vk})
      (flow/dispatch ::add-files {:pos center :files files :viewport-key vk}))))

;; ---------------------------------------------------------------------------
;; Pasting and dropping files

(defn- frame-center
  "The middle of the selected frame, if a frame is selected. Original: K9e."
  [db vk]
  (some #(when (= :frame (get-in % [:data :object-type])) (rect/center (get-in % [:data :rect])))
        (flow/sub db :board.selection.state/selected-objects vk)))

;; Files pasted or dropped on the board are added as if picked (NRg): at the
;; spot they were dropped, else in the middle of the selected frame or the view.
(hooks/add-hook :common.clipboard.state/paste ::paste-files
                (fn [db vk {:keys [files pos]}]
                  (if (and (seq files) (flow/sub db :board.state.access/readwrite? vk))
                    (add-files db (cond-> {:files (vec files) :viewport-key vk}
                                    pos (assoc :pos pos)
                                    (nil? pos) (assoc :center (or (frame-center db vk)
                                                                  (flow/sub db ::viewport/visible-canvas-center vk)))))
                    db)))

(defn files-in-drag?
  "Whether a drag event carries files. Original: Aid."
  [^js e]
  (boolean (some-> (.-dataTransfer e) .-types (.includes "Files"))))

(defn drop-files!
  "Adds the files dropped on viewport `vk` where they were dropped. Original:
  Ceh (through psd and the paste handler)."
  [vk ^js e]
  (let [data (.-dataTransfer e)
        files (vec (array-seq (.-files data)))
        pos (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-clientX e) :y (.-clientY e)})]
    (when (seq files)
      (flow/dispatch :common.clipboard.state/handle-paste vk {:files files :pos pos
                                                              :html (.getData data "text/html")
                                                              :text (.getData data "text/plain")}))))
