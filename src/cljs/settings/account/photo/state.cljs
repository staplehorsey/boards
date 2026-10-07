(ns settings.account.photo.state
  "The profile photo: a picture resized to 140×140 and kept as the
  account's photo, or removed. Original: settings.account.photo.state
  (F0i, G0i, H0i, main.js:370409-370433), which uploads the resized picture
  and saves its URL; this server takes the small picture with
  account.update-profile and serves it at /avatars/{user-id}."
  (:require [app.api :as api]
            [uni.flow :as flow]))

(def ^:private size 140)

(defn- resize!
  "A promise of `file` drawn into a size×size square (covering it), as a
  PNG data URL."
  [^js file]
  (js/Promise.
   (fn [resolve reject]
     (let [url (js/URL.createObjectURL file)
           img (js/Image.)]
       (set! (.-onload img)
             (fn []
               (js/URL.revokeObjectURL url)
               (let [canvas (js/document.createElement "canvas")
                     ctx (.getContext canvas "2d")
                     w (.-naturalWidth img) h (.-naturalHeight img)
                     side (min w h)]
                 (set! (.-width canvas) size)
                 (set! (.-height canvas) size)
                 (.drawImage ctx img (/ (- w side) 2) (/ (- h side) 2) side side 0 0 size size)
                 (resolve (.toDataURL canvas "image/png")))))
       (set! (.-onerror img) (fn [] (js/URL.revokeObjectURL url) (reject "Could not resize image")))
       (set! (.-src img) url)))))

(flow/reg-event ::update-profile-success
                ;; Original: G0i.
                (fn [db photo-url] (assoc-in db [:user :photo-url] photo-url)))

(flow/reg-sub ::error ::error)

(flow/reg-event ::failed (fn [db message] (assoc db ::error message)))

(flow/reg-event ::upload-success
                (fn [db data-url]
                  (api/request (dissoc db ::error) {:action "account.update-profile" :params {:photo-url data-url}}
                               #(flow/dispatch ::update-profile-success (get-in % [:body :photo-url]))
                               #(flow/dispatch ::failed "Couldn't upload photo, please try again"))))

(flow/reg-event ::update-photo
                ;; Original: F0i.
                (fn [db ^js file]
                  (if (and file (re-find #"^image/" (or (.-type file) "")))
                    (-> (resize! file)
                        (.then #(flow/dispatch ::upload-success %))
                        (.catch #(flow/dispatch ::failed "Could not resize image")))
                    (flow/dispatch ::failed "That file isn't a picture."))
                  db))

(flow/reg-event ::remove-photo
                ;; Original: H0i.
                (fn [db]
                  (let [before (get-in db [:user :photo-url])]
                    (-> (assoc-in db [:user :photo-url] nil)
                        (api/request {:action "account.update-profile" :params {:remove-photo true}}
                                     nil
                                     (fn [_]
                                       (flow/dispatch ::update-profile-success before)
                                       (flow/dispatch ::failed "Couldn't remove photo, please try again")))))))
