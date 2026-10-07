(ns board.share.state.copy
  "The export dialog's preview image, and Copy. Original:
  board.share.state.copy (render-image, render-image-url, image-url,
  image-error; fei, main.js:348179) and the copy button (Pei, 348340)."
  (:require [board.share.image.state :as image]
            [board.share.out :as out]
            [board.share.state.core :as core]
            [items.state :as items]
            [items.state.select]
            [uni.flow :as flow]))

(flow/reg-sub ::image-url (fn [db] (get-in db [::image :url])))
(flow/reg-sub ::image-error? (fn [db] (boolean (get-in db [::image :error?]))))
(flow/reg-sub ::copy-state (fn [db] (get db ::copy :ready)))

(defn- board-id [db] (flow/sub db :items.state.select/item-id))

(defn render-opts
  "What FRf is asked for: the selection when exporting only that, the size as
  the scale and the canvas color unless it is left out."
  [db]
  (let [ids (when (flow/sub db ::core/selection-only?) (not-empty (core/selected-ids db)))]
    {:ids ids
     :scale (flow/sub db ::core/size)
     :max-pixels 268435456
     :transparent? (not (flow/sub db ::core/include-background?))
     :watermark? (out/watermark? db)
     :color-mapping (out/color-mapping db (board-id db))}))

(defn render-image
  "Renders the preview. Original: render-image (oei)."
  [db]
  (let [token (inc (or (::token db) 0))
        children (items/children db (board-id db))
        opts (render-opts db)
        progress (fn [p] (flow/dispatch :board.share.out/set-image-progress p))]
    (js/setTimeout
     (fn []
       (-> (out/render-image children (assoc opts :progress progress))
           (.then (fn [blob] (progress 1) (flow/dispatch ::image/get-image-callback #(flow/dispatch-next % ::render-image-url token blob))))
           (.catch (fn [e]
                     (js/console.error "Error creating board image" e)
                     (flow/dispatch ::image/get-image-callback #(flow/dispatch-next % ::render-image-url token nil))))))
     0)
    (assoc db ::token token)))

(flow/reg-event ::render-image render-image)

(defn render-image-url
  "Shows the rendered image, or notes that it failed. Original: render-image-url."
  [db token blob]
  (if (= token (::token db))
    (do (when-let [old (get-in db [::image :url])] (js/URL.revokeObjectURL old))
        (assoc db ::image (if blob {:url (js/URL.createObjectURL blob)} {:error? true})))
    db))

(flow/reg-event ::render-image-url render-image-url)

(defn reset-image-state
  "Forgets the image when the dialog closes. Original: reset-image-state."
  [db]
  (when-let [old (get-in db [::image :url])] (js/URL.revokeObjectURL old))
  (-> db (dissoc ::image) (update ::token (fnil inc 0)) core/forget-version))

(flow/reg-event ::reset-image-state reset-image-state)

(defn copy
  "Copies the image to the clipboard; the button reads Copied for a second."
  [db]
  (let [children (items/children db (board-id db))
        opts (render-opts db)
        done! (fn [state] (flow/dispatch ::set-copy-state state))]
    (js/setTimeout
     (fn []
       (-> (out/render-image children opts)
           (.then (fn [^js blob]
                    (when-not blob (throw (js/Error. "no image")))
                    (js/navigator.clipboard.write #js [(js/ClipboardItem. #js {"image/png" blob})])))
           (.then (fn [] (done! :copied) (js/setTimeout #(done! :ready) 1000)))
           (.catch (fn [e] (js/console.warn "Copy failed" e) (done! :ready)))))
     0)
    (assoc db ::copy :copying)))

(flow/reg-event ::copy copy)
(flow/reg-event ::set-copy-state (fn [db state] (assoc db ::copy state)))
