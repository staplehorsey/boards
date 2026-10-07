(ns board.share.copy-as
  "Copying the selection (or the whole board) to the clipboard as a picture:
  the PNG of the board's own renderer, in the board's colors or those of a color
  mode, with the canvas color or without it. Original: BGg and AGg
  (main.js:306785-306815) over FRf."
  (:require [app.snackbar.state :as snackbar]
            [board.frame.model :as frame]
            [board.selection.state]
            [board.share.out :as out]
            [items.state :as items]
            [theme.model.token :as token]
            [theme.state :as theme]
            [uni.flow :as flow]))

(def ^:private max-pixels 67000000)

(defn- plain-frame?
  "A selected plain frame (a section) is copied as its content, without a margin."
  [object]
  (and object (= :frame (get-in object [:data :object-type])) (= :plain (get-in object [:data :frame-type]))))

(defn render-options
  "What the renderer is asked for. `mode` is a color mode, :light or :dark, the
  board's own when nil; `transparent?` leaves the canvas color out (the default
  for \"Copy as PNG\"). Original: AGg's options (YB and aA)."
  [db vk {:keys [transparent? mode] :or {transparent? true}}]
  (let [board-id (:file-id vk)
        selected (flow/sub db :board.selection.state/selected-object-ids vk)
        first-object (some->> (first selected) (items/get-item db))
        t (flow/sub db ::theme/theme board-id)
        mapping (case mode
                  :dark (token/dark-color-map t)
                  :light (token/light-color-map t)
                  (out/color-mapping db board-id))]
    {:ids (when (seq selected)
            (into #{} (map :item-id) (flow/sub db :board.selection.state/selected-objects-with-children vk)))
     :scale (or (some-> js/window .-devicePixelRatio) 1)
     :max-pixels max-pixels
     :transparent? transparent?
     :content-only? (plain-frame? first-object)
     :watermark? (out/watermark? db)
     :color-mapping mapping}))

(defn- snackbar! [m] (flow/dispatch :app.snackbar.state/show-snackbar m))

(defn copy-as-image!
  "Puts the picture of the selection on the clipboard, saying so as it goes.
  Original: AGg."
  [db vk & {:as options}]
  (let [children (items/children db (:file-id vk))
        opts (render-options db vk options)
        id "copying-as-image"
        started (js/Date.now)]
    (if-not (exists? js/ClipboardItem)
      (snackbar! {:title "Sorry, that didn't work" :icon :alert-triangle-20 :icon-color "oklch(70% 0.1776 16)"})
      (do
        (snackbar! {:id id :title "Copying as image..." :icon :check-square-outline-20 :duration nil})
        (-> (js/navigator.clipboard.write
             #js [(js/ClipboardItem. #js {"image/png" (-> (out/render-image children opts)
                                                          (.then (fn [blob] (or blob (throw (js/Error. "nothing to copy"))))))})])
            (.then (fn []
                     (snackbar! {:id (when (< (- (js/Date.now) started) 250) id) :title "Copied as image"
                                 :icon :check-square-outline-20 :icon-color "oklch(73% 0.108778 184)"})))
            (.catch (fn [e]
                      (js/console.warn "Copy as image: clipboard write failed" e)
                      (snackbar! {:id id :title "Sorry, that didn't work" :icon :alert-triangle-20
                                  :icon-color "oklch(70% 0.1776 16)"}))))))
    nil))
