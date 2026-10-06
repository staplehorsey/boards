(ns board.link.state
  "The link tool and adding links. Original: board.link.state (the :link
  pri-tool, main.js:460875-460900, and tmf, main.js:270810)."
  (:require [app.api :as api]
            [board.link.object :as link]
            [app.root.state :as root]
            [board.input.state]
            [board.link.canvas]
            [board.movable.state.add :as add]
            [items.state :as items]
            [red.hooks :as hooks]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.track.state :as track]
            [clojure.string :as str]
            [board.tool.state :as tool]
            [search.state.link]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :link [k]
  {:key k :type :link :icon :link-20 :tooltip "Link" :shortcut ["K"] :no-object-select? true})

(def add-link-modal
  "The id of the popup that asks for the address. Original: IYk."
  ::add-board-link)

(defn show-add-link
  "Picks the link tool and opens the popup. Original: IXg."
  [db & _]
  (-> db
      (tool/select-pri-tool :link)
      (root/set-modal-view add-link-modal)
      (flow/dispatch-next :search.state.link/begin-search)))

(flow/reg-event ::show-add-link show-add-link)

(defn close-add-link
  "Closes the popup and puts the tool down. Original: FAh."
  [db]
  (root/close-modal db add-link-modal))

(flow/reg-event ::close-add-link close-add-link)

;; The page's title and icon come from the server (link.enrich, the original's
;; links.enrich IZe); without a server, or when it fails, the link keeps its
;; address and the fallback icon. Original: enrich-fail.
(flow/reg-event ::enrich-fail (fn [db & _] db))

(defn enrich
  "Asks the server for the title, icon and picture of the page link object
  `object-id` of board `file-id` goes to, and saves them in it (unnoticed by
  undo: it is the page's answer, not an edit)."
  [db file-id object-id]
  (let [object (get-in db [:items file-id :woc :items object-id])
        url (get-in object [:data :url])]
    (if (and (api/server-mode?) url (str/starts-with? url "http"))
      (do (-> (api/call! "link.enrich" {:url url :assets? true})
              (.then (fn [{:keys [title icon image]}]
                       (if (or title icon image)
                         (flow/dispatch ::enriched file-id object-id {:title title :icon icon :image image})
                         (flow/dispatch ::enrich-fail))))
              (.catch (fn [_] (flow/dispatch ::enrich-fail))))
          db)
      (flow/dispatch-next db ::enrich-fail))))

(flow/reg-event ::enrich enrich)

(defn enriched
  "Saves the page's `title`, `icon` and `image` (data URIs) in the link."
  [db file-id object-id {:keys [title icon image]}]
  (if-let [object (get-in db [:items file-id :woc :items object-id])]
    (if (get-in object [:data :deleted])
      db
      (binding [track/*tracking?* false]
        (let [object (-> object
                         (assoc-in [:data :enrich-title] (some-> title (subs 0 (min 200 (count title)))))
                         (assoc-in [:data :icon-url] (link/safe-data-uri icon link/max-icon-chars))
                         (assoc-in [:data :enrich-image] (link/safe-data-uri image link/max-image-chars)))
              object (render/render-object object (placeholder/render-context db file-id))]
          (upd/update-object db object))))
    db))

(flow/reg-event ::enriched enriched)

(defmethod root/on-close-modal add-link-modal [db _]
  ;; Closing the popup any other way puts the tool down too.
  (if (= :link (:key (tool/active-pri-tool db))) (tool/unset-pri-tool db) db))

;; A link has no text block until its text is edited (the bar's Add text, or Enter): the
;; editor needs one to type into. Original: a link's content is one empty paragraph, whose
;; text the renderer replaces with the address (dZe).
(defn- ensure-text-block
  [db id]
  (let [object (items/get-item db id)]
    (if (and object (= :link (get-in object [:data :object-type])) (empty? (get-in object [:data :content])))
      (upd/update-object-f db id
                           #(render/render-object (assoc-in % [:data :content] (add/block))
                                                  (placeholder/render-context db (:parent-id %))))
      db)))

(hooks/add-hook :board.input.state/did-set-input-object-id ::ensure-text-block ensure-text-block)
