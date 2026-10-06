(ns board.viewport.views
  "The board viewport: the canvas plus everything layered over it (overlays,
  toolbars, action bar, context bar). Original: C6h (main.js:344880)."
  (:require [app.api :as api]
            [board.actionbar.views :as actionbar]
            [board.attachment.state :as attachment]
            [board.canvas.views :as canvas]
            [board.canvas.views.overlay :as overlay]
            [board.canvas.views.touch :as touch]
            [board.canvas.pointer.views :as pointer]
            [board.comment.box :as comment-box]
            [board.image.crop.state]
            [board.image.crop.views :as crop-views]
            [board.plan.note.views :as note-views]
            [board.timer.views :as timer-views]
            [board.voting.session :as voting-session]
            [board.voting.views :as voting-views]
            [board.comment.views :as comment-views]
            [board.contextbar.api]
            [board.contextbar.views :as contextbar]
            [board.editor.views :as editor-views]
            [board.group.object.views :as group-views]
            [board.history.state]
            [board.limit.views :as limit-views]
            [board.link.player :as link-player]
            [board.attachment.upload-overlay :as upload-overlay]
            [board.video.views :as video-views]
            [board.multiplayer.views :as mp-views]
            [board.present.api]
            [board.present.views :as present-views]
            [board.tool.state]
            [board.toolbar.api :as toolbar-api]
            [board.toolbar.views :as toolbar]
            [board.viewport.state :as viewport]
            [board.viewport.zoom :as zoom]
            [app.keyboard.state]
            [app.pane.views :as pane-views]
            [items.model]
            [red.keyboard :as keyboard]
            [red.platform :as platform]
            [red.react :as react]
            [theme.state.token :as token]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defonce viewport-key-context (react/create-context ":viewport-key" nil))

(def viewport-class (str (gensym "viewport")))

(defn- object-layer
  "DOM over the canvas that moves with the board: the frame a video link plays in (HXg,
  board.link.player), the text editor of the object being edited (rRg) and the players of video
  attachments (Ydh, board.video.views). The original's table layer (ROh) is the table's own
  (board.table.views), and its layers for images and files being uploaded (TRg, CRg) are the
  progress overlays of board.attachment.upload-overlay. Original: x6h."
  [vk]
  [:div (merge {:class (cx (css :position :absolute :top 0 :left 0 :width "100%" :height "100%" "us-4f9e728c us-4275dd15")
                           (css :overflow :clip)
                           (css :pointer-events :none)
                           ;; "& > *" {:pointer-events :auto}
                           "us-6252d15d")}
               (canvas/surface-attrs vk))
   [editor-views/editor vk]
   ;; A video link's player, over its card (the original's HXg).
   [:f> link-player/player vk]
   ;; The players of video attachments (Ydh).
   [video-views/players vk]
   ;; The rings of the files going up (CRg).
   [upload-overlay/uploads vk]])

(defonce ^{:doc "The hidden image input, for tools that pick an image. Original: ORg."} image-input (atom nil))

;; Replacing the picture of an :image object (QRg, GRg): our images are :attachment objects,
;; replaced through board.attachment.state (the picked or dropped file replaces the selected one).
(defn- image-input-el
  "Original: RRg."
  []
  [:input {:type "file" :accept ".jpg, .jpeg, .png, .gif, .svg, .webp, .avif"
           :ref #(reset! image-input %)
           :class (css :display :none)}])

(defn- upload-form
  "A hidden file input, opened by id. Original: yRg / EKh."
  [vk kind]
  [:form {:enc-type "multipart/form-data"
          :class (css :position :absolute :clip "rect(0, 0, 0, 0)")
          :on-submit #(.preventDefault %)}
   [:input {:id (str "upload-" (name kind) "-" (items.model/short-id (:file-id vk)))
            :type "file" :multiple true
            :accept (when (= kind :image) ".jpg, .jpeg, .png, .gif, .svg, .webp, .avif")
            ;; Original: AKh, zKh (the picked files are added, then the form resets).
            :on-change (fn [^js e]
                         (let [input (.-target e)
                               files (vec (array-seq (.-files input)))]
                           (when (seq files) (attachment/add-picked-files vk files))
                           (.reset (.-form input))))}]])

(defn- modified? [^js e] (or (.-altKey e) (.-metaKey e) (.-ctrlKey e) (.-shiftKey e)))

(defn- typing-target?
  "Whether a key event belongs to a text field or a button. Part of kVg."
  [^js e]
  (let [t (.-target e)]
    (and (instance? js/Element t)
         (or (.-isContentEditable t) (#{"INPUT" "TEXTAREA"} (.-tagName t))
             (some? (.closest t "button, input, textarea, select, [role=button]"))))))

(defn- on-key-down
  "Space arms panning; z (alt-z) sets the zoom-in (out) mode. Original: kVg."
  [vk ^js e]
  (let [k (keyboard/key-name e)]
    (cond
      (and (= "space" k) (not (typing-target? e)))
      (do (pointer/space-down! vk e)
          (when-not (modified? e) (.preventDefault e)))

      (= "z" k)
      (cond (not (modified? e)) (do (flow/dispatch ::viewport/set-zoom-mode :in :quiet) (.preventDefault e))
            (.-altKey e) (do (flow/dispatch ::viewport/set-zoom-mode :out :quiet) (.preventDefault e))))))

(defn- on-key-up
  "Original: mVg."
  [vk ^js e]
  (let [k (keyboard/key-name e)]
    (cond
      (= k (if platform/mac? "cmd" "ctrl")) (do (flow/dispatch ::viewport/set-zoom-mode nil :quiet)
                                                (when platform/mac? (pointer/space-up! vk)))
      (= "space" k) (pointer/space-up! vk)
      (= "z" k) (flow/dispatch ::viewport/set-zoom-mode nil :quiet))))

(defn- board-mode-active?
  "Original: the guard in yVg (the board keyboard mode is active and no modal
  binding set is mounted)."
  []
  (and (contains? (flow/sub @flow/app-db :app.keyboard.state/mode->context) :kb-mode/board)
       (not (keyboard/modal?))))

(defn- keyboard*
  "Window key listeners while the viewport is active. Original: AVg/NLh."
  [vk]
  (react/use-effect
   (fn []
     (let [down #(when (board-mode-active?) (on-key-down vk %))
           up #(when (board-mode-active?) (on-key-up vk %))
           ;; Two-finger moves don't pinch-zoom the page. Original: nVg.
           touch (fn [^js e] (when (and (board-mode-active?) (= 2 (.. e -touches -length))) (.preventDefault e)))
           touch-opts #js {:passive false}]
       (.addEventListener js/window "keydown" down false)
       (.addEventListener js/window "keyup" up false)
       (.addEventListener js/window "touchmove" touch touch-opts)
       (fn []
         (.removeEventListener js/window "keydown" down false)
         (.removeEventListener js/window "keyup" up false)
         (.removeEventListener js/window "touchmove" touch touch-opts))))
   #js [vk])
  nil)

(defn- keyboard
  "Original: BVg."
  [vk]
  (when-not (false? (:active? (react/use-context pane-views/pane-context)))
    [:f> keyboard* vk]))

(def interactive-class
  "Marks objects that take the pointer (embeds, comments). Original: Q1f."
  (str (gensym "int")))

(defn- interactive-objects-style
  "Turns interactive objects off while a placement tool is active.
  Original: R1f."
  []
  (when-not (<sub :board.tool.state/interactive-objects-enabled?)
    [:style (str "." interactive-class " {\n  pointer-events: none;\n}")]))

(defn viewport
  [{:keys [file-id] :as vk}]
  ;; Image cropping (:board.image.crop.state/editing-image?) hides the context bar
  ;; (board.contextbar.api/show-contextbar?).
  (let [bg (token/theme-csscol file-id :canvas)]
    ;; The wheel pans and zooms (z$g), and touches and gestures too (ZP).
    ^{:key vk}
    [:div {:ref (touch/viewport-ref vk)
           :class (cx viewport-class (css :position :relative :flex-grow 1))
           :style {:background-color bg}
           ;; Files dropped on the board are added to it (Ceh).
           :on-drag-over (fn [^js e]
                           (when (attachment/files-in-drag? e)
                             (.preventDefault e)
                             (set! (.. e -dataTransfer -dropEffect) "copy")))
           :on-drop (fn [^js e]
                      (when (attachment/files-in-drag? e)
                        (.preventDefault e)
                        (attachment/drop-files! vk e)))
           "data-editor-scroll-mode" "board"}
     ;; d1h (stats) is a debug overlay the local app does not have.
     ^{:key "kb"} [:f> keyboard vk]
     ^{:key "in"} [interactive-objects-style]
     ^{:key "cn"} [canvas/canvas-container vk]
     (when-not (<sub :board.history.state/history-mode? (:pane-id vk))
       ^{:key "ob"} [object-layer vk])
     (when (<sub ::viewport/canvas-ready? vk)
       ^{:key "co"}
       [overlay/svg-layer vk {:class (css :pointer-events :none)}
        [mp-views/cursors vk]
        [voting-session/bubbles vk]
        [crop-views/overlay vk]
        (when-not (<sub :board.history.state/history-mode? (:pane-id vk))
          [comment-views/comments-overlay vk])])
     ^{:key "zm"} [zoom/zoom-overlay vk]
     ^{:key "ac"} [group-views/exit-group-button vk]
     ^{:key "ab"} [actionbar/actionbar vk]
     ^{:key "cm"} [comment-box/popover vk]
     ;; The timer is hidden in history mode and while cropping an image (C6h).
     (when-not (or (<sub :board.history.state/history-mode? (:pane-id vk))
                   (<sub :board.image.crop.state/editing-image?))
       ^{:key "tm"} [timer-views/timer vk])
     ^{:key "note"} [note-views/modal vk]
     ^{:key "vt"} [voting-views/start-panel vk]
     ^{:key "vb"} [voting-session/session-bar vk]
     ^{:key "crop"} [crop-views/bar vk]
     (when (<sub :board.contextbar.api/show-contextbar? vk)
       ^{:key "cb"} [contextbar/contextbar vk])
     ;; The image input and upload forms belong to the toolbar's tools.
     (when (<sub ::toolbar-api/show-toolbar? vk)
       [:<>
        ^{:key "tb"} [toolbar/toolbar vk]
        ^{:key "ii"} [image-input-el]
        ^{:key "uf"} [upload-form vk :file]
        ^{:key "ui"} [upload-form vk :image]])
     ^{:key "mp"} [mp-views/broadcaster vk]
     ;; Jbh is the broadcaster above. X_h is the comment popover (cm), F2h the voting panel and
     ;; session bar (vt, vb), yff the zoom mode overlay (zm). j6h shows the tour of an
     ;; announcement, and the original registers none (onboarding.tour.views/tour-view** has
     ;; only its nil default).
     ;; vRh (the timer) is ^{:key "tm"} above.
     ;; TODO(port): gch (the Following badge, which needs following another viewer).
     (when (<sub :board.present.api/presenting? vk)
       ^{:key "present"} [present-views/presenting vk])
     ^{:key "lm"} [limit-views/limit-callout file-id]]))
