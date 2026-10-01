(ns board.viewport.views
  "The board viewport: the canvas plus everything layered over it (overlays,
  toolbars, action bar, context bar). Original: C6h (main.js:344880)."
  (:require [board.actionbar.views :as actionbar]
            [board.canvas.views :as canvas]
            [board.canvas.views.overlay :as overlay]
            [board.comment.views :as comment-views]
            [board.contextbar.api]
            [board.editor.views :as editor-views]
            [board.history.state]
            [board.toolbar.api :as toolbar-api]
            [board.toolbar.views :as toolbar]
            [board.viewport.state :as viewport]
            [red.react :as react]
            [theme.state.token :as token]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defonce viewport-key-context (react/create-context ":viewport-key" nil))

(def viewport-class (str (gensym "viewport")))

(defn- object-layer
  "DOM over the canvas that moves with the board: the text editor of the
  object being edited. Original: x6h.
  TODO(port): the other object layers (ROh, rRg, TRg, CRg: embeds, videos,
  link previews, tables)."
  [vk]
  [:div (merge {:class (cx (css :position :absolute :top 0 :left 0 :width "100%" :height "100%" "us-4f9e728c us-4275dd15")
                           (css :overflow :clip)
                           (css :pointer-events :none)
                           ;; "& > *" {:pointer-events :auto}
                           "us-6252d15d")}
               (canvas/surface-attrs vk))
   [editor-views/editor vk]])

(defn viewport
  [{:keys [file-id] :as vk}]
  ;; TODO(port): history mode (:board.history.state/history-mode? pane-id),
  ;; presenting (:board.present.api/presenting?) and image cropping
  ;; (:board.image.crop.state/editing-image?) hide parts of the chrome.
  (let [bg (token/theme-csscol file-id :canvas)]
    ;; TODO(port): touch, wheel and gesture handlers (ZP: I$g, N$g, O$g, z$g, P$g).
    ^{:key vk}
    [:div {:class (cx viewport-class (css :position :relative :flex-grow 1))
           :style {:background-color bg}
           "data-editor-scroll-mode" "board"}
     ;; TODO(port): d1h (stats), BVg (keyboard), R1f (input).
     ^{:key "cn"} [canvas/canvas-container vk]
     (when-not (<sub :board.history.state/history-mode? (:pane-id vk))
       ^{:key "ob"} [object-layer vk])
     (when (<sub ::viewport/canvas-ready? vk)
       ^{:key "co"}
       [overlay/svg-layer vk {:class (css :pointer-events :none)}
        [:g]
        (when-not (<sub :board.history.state/history-mode? (:pane-id vk))
          [comment-views/comments-overlay vk])])
     ^{:key "ab"} [actionbar/actionbar vk]
     ;; TODO(port): the hidden image input (RRg) and upload forms (yRg) after the toolbar.
     (when (<sub ::toolbar-api/show-toolbar? vk)
       ^{:key "tb"} [toolbar/toolbar vk])
     ;; TODO(port): yff (zoom), oAh, Jbh, gch, f0h (context bar), X_h,
     ;; vRh, F2h, RRg/yRg (toolbar inputs), j6h (tour), $ch (presenting), Q0h.
     ]))
