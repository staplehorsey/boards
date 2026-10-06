(ns board.attachment.access
  "Who can read an attachment's file: whoever can read the board it is on, and,
  when \"Anyone with the link\" is on, anyone who has its address (signed in or
  not), as in a drive. The server decides (`assets.set-link-access`, docs/SERVER.md);
  this is the switch in the attachment's context bar, for those who may edit the
  board, with a server."
  (:require [app.api :as api]
            [board.contextbar.views.controls :as c]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(defn asset-ids
  "The ids of the files an attachment object is: its upload and its thumbnail."
  [object]
  (let [thumb (get-in object [:data :attachment :metadata :thumbnail-url])
        thumb-id (some->> thumb (re-find #"/assets/([0-9a-f-]{36})") second)]
    (vec (remove nil? [(some-> (get-in object [:data :attachment :attachment-id]) str) thumb-id]))))

(defn link-access-button
  "The \"Anyone with the link\" switch of attachment `object`."
  [object]
  (r/with-let [on? (r/atom nil)
               ids (asset-ids object)
               _ (if (api/server-mode?)
                   (-> (api/call! "assets.get-link-access" {:asset-ids ids})
                       (.then #(reset! on? (boolean (:link-access %))))
                       (.catch (fn [_] (reset! on? :unavailable))))
                   (reset! on? :unavailable))]
    (when (and (api/server-mode?) (not= :unavailable @on?) (some? @on?)
               (<sub :workspace.state.get/editor?))
      [c/button {:icon :link-20 :data-wc "attachment-link-access" :active? @on?
                 :tooltip (str "Anyone with the link: " (if @on? "on" "off"))
                 :aria-label "Anyone with the link"
                 :on-click (fn []
                             (let [next (not @on?)]
                               (-> (api/call! "assets.set-link-access" {:asset-ids ids :on next})
                                   (.then #(reset! on? (boolean (:link-access %))))
                                   (.catch (fn [e] (js/console.warn "Link access not changed" (clj->js e)))))))}])))
