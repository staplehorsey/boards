(ns common.attachment.views.pdf
  "The viewer a PDF opens in (the Preview button, and a PDF file in a doc): a
  dark dialog over the page with the browser's own PDF viewer in it, and a
  close button. The file is asked for as it is shown inline. Original:
  common.attachment.views.pdf/pdf-viewer-modal (bhi, e7h; main.js:323384)."
  (:require [app.root.state]
            [app.root.views :as root-views]
            [board.attachment.upload :as upload]
            [common.dialog :as dialog]
            [common.icon :as icon]
            [reagent.core :as r]
            [uni.flow :as flow]))

(defn- viewer
  "Original: bhi."
  [{:keys [attachment]}]
  (r/with-let [url (r/atom nil)
               _ (-> (upload/download-url (:attachment-id attachment))
                     (.then #(reset! url %))
                     (.catch #(js/console.warn "Could not get the file" %)))
               close #(flow/dispatch :app.root.state/close-modal)]
    (when @url
      [dialog/dialog {:dark-bg? true
                      :class "us-ce2dd3d0 us-4c9cda9c us-5579aedf us-ef238612"
                      :on-close close}
       [:div {:class "us-7d33ea40 us-49cc43dd us-60085b33 us-095ad1d2 us-44a0e978 us-2f4d71c1 us-4bff2973 us-9939608a"}
        [:button {:type :button :on-click close
                  :class "us-0874e10e us-75801d75 us-089367ae us-988527a3 us-29a0b051 us-2c0f3c06 us-21b2f230 us-b0149362 us-ee7f8558 us-34019d5b"}
         [:span {:class "us-28e93414"} "Close"]
         [icon/icon {:icon :close-40 :width 50 :height 50 :color "#FFFFFF" :class "us-ee2e89a3"}]]
        [:iframe {:src @url :class "us-0874e10e us-49cc43dd us-4286499f"}]]])))

(defmethod root-views/modal-view* ::pdf-viewer-modal [_ args] [viewer args])
