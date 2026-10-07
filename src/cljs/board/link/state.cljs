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
            [app.snackbar.state :as snackbar]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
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
;; address and the fallback icon. A shim that changes nothing, kept so a failed
;; or skipped enrich dispatches the original's event: its enrich-fail only
;; clears the per-object "enriching" flag the original keeps while the request
;; runs, and we keep no such flag. Original: enrich-fail (HZe).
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

;; ---------------------------------------------------------------------------
;; Playing a video link: the card's play button puts its video in a frame over the card
;; (board.link.player). Original: board.link.state/play (wZe), stop (xZe) and
;; playing-object (zZe).

(flow/reg-sub ::playing-object-id (fn [db _] (get-in db [::root :playing-object-id])))

(flow/reg-sub ::playing-object
              ;; The object being played, while there is one that has not been deleted.
              (fn [{:keys [id items]} _vk]
                (when-let [o (and id (get items id))]
                  (when-not (get-in o [:data :deleted]) o)))
              (fn [vk] {:id [::playing-object-id] :items [:items.state/parent-children (:file-id vk)]}))

(defn play
  "Plays the video of link `id` on its card."
  [db id]
  (assoc-in db [::root :playing-object-id] id))

(flow/reg-event ::play play)

(defn stop
  "Puts the video away; the card shows its picture again."
  [db & _]
  (update db ::root dissoc :playing-object-id))

(flow/reg-event ::stop stop)

;; ---------------------------------------------------------------------------
;; What a link is busy with (the server's answer awaited): the bar's snapshot button waits.

(flow/reg-sub ::busy (fn [db _] (get-in db [::root :busy] #{})))
(flow/reg-sub ::busy? (fn [busy id] (contains? busy id)) [::busy])

(defn busy
  "Marks link `id` busy (or, with `on?` false, not)."
  [db id on?]
  (update-in db [::root :busy] (fnil (if on? conj disj) #{}) id))

;; ---------------------------------------------------------------------------
;; Page snapshots: a picture of the page, taken by the server's browser (link.snapshot,
;; docs/SERVER.md "Page snapshots"), becomes the card's picture. Original:
;; board.link.state/take-snapshot (q_), take-snapshot-success (zYm), take-snapshot-failed (VZe),
;; remove-snapshot (UZe) and refresh-snapshot (XZe).

(def snapshot-sizes
  "What the bar's snapshot menu offers: [label icon request]. A request without :height takes
  the whole page. Original: QXg."
  [["Thumbnail" :snapshot-thumbnail-20 {:width 1024 :height 1024 :scale 0.25}]
   ["Desktop head" :snapshot-desktop-head-20 {:width 1024 :height 768 :scale 2}]
   ["Desktop full" :snapshot-desktop-full-20 {:width 1024 :scale 2}]
   ["Mobile head" :snapshot-mobile-head-20 {:width 375 :height 667 :scale 2 :mobile? true}]
   ["Mobile full" :snapshot-mobile-full-20 {:width 375 :scale 2 :mobile? true}]])

(def ^:private max-card-width "The widest a snapshot's card starts out." 800)

(defn- object-of [db file-id id] (get-in db [:items file-id :woc :items id]))

(defn snapshot-params
  "The request that took `object`'s snapshot (kept in it), or nil."
  [object]
  (:request (get-in object [:data :snapshot])))

(defn- finish
  "Saves what `update-fn` makes of link `id`, rendered, as an edit that can be undone."
  [db file-id id update-fn operation]
  (if-let [object (object-of db file-id id)]
    (if (get-in object [:data :deleted])
      db
      (let [object (render/render-object (update-fn object) (placeholder/render-context db file-id))]
        (-> (upd/update-object db object)
            (undo/reg-checkpoint :operation operation))))
    db))

(defn take-snapshot
  "Asks the server for a picture of link `id`'s page, as `request` ({:width :height :scale :mobile?};
  the whole page without :height). The picture is the card's, shaped as it came."
  [db file-id id request]
  (let [object (object-of db file-id id)
        url (get-in object [:data :url])]
    (cond
      (not (and object (some? url))) db
      (not (api/server-mode?))
      (snackbar/show-error db {:title "Page snapshots need the Boards server."})
      :else
      (do (-> (api/call! "link.snapshot" (cond-> {:url (link/normalize-url url) :width (:width request) :scale (:scale request)}
                                           (:height request) (assoc :height (:height request))
                                           (:mobile? request) (assoc :mobile true)))
              (.then (fn [{:keys [image width height]}]
                       (flow/dispatch ::snapshot-taken file-id id request {:image image :width width :height height})))
              (.catch (fn [e] (flow/dispatch ::snapshot-failed file-id id e))))
          (busy db id true)))))

(flow/reg-event ::take-snapshot take-snapshot)

(defn snapshot-taken
  "The picture came: the card shows it, as big as it is in pixels of the screen (at most
  `max-card-width` wide)."
  [db file-id id request {:keys [image width height]}]
  (let [db (busy db id false)
        screen (max 1 (:scale request 1))
        w (/ width screen) h (/ height screen)
        k (min 1 (/ max-card-width w))
        size {:width (js/Math.round (* w k)) :height (js/Math.round (* h k))}]
    (if-let [image (link/safe-data-uri image link/max-snapshot-chars)]
      (finish db file-id id
              (fn [o] (-> o
                          (assoc-in [:data :enrich-image] image)
                          (assoc-in [:data :size] size)
                          (assoc-in [:data :snapshot] {:request request})
                          ;; The card has the picture's width and the frame round it.
                          (update-in [:data :rect] assoc :width (+ (:width size) 16))))
              :undo/take-snapshot)
      (snackbar/show-error db {:title "The snapshot could not be used."}))))

(flow/reg-event ::snapshot-taken snapshot-taken)

(defn snapshot-failed
  "The server could not picture the page. Original: take-snapshot-failed."
  [db _file-id id e]
  (let [body (:body e)
        title (case (:error body)
                "snapshots-unavailable" "This server cannot take page snapshots."
                "link-unreachable" "That page didn't load."
                "bad-request" "That isn't a public web address."
                "The snapshot could not be taken.")]
    (snackbar/show-error (busy db id false) {:title title})))

(flow/reg-event ::snapshot-failed snapshot-failed)

(defn remove-snapshot
  "Takes the card's picture and its size away: the link is a plain one again. Original: UZe."
  [db file-id id]
  (finish db file-id id
          (fn [o] (-> o
                      (update :data dissoc :enrich-image :size :snapshot)
                      (update-in [:data :rect] dissoc :width :height)))
          :undo/remove-snapshot))

(flow/reg-event ::remove-snapshot remove-snapshot)

(defn refresh-snapshot
  "Takes link `id`'s snapshot again, at the size it was, if it has one (its address changed).
  Original: refresh-snapshot (XZe)."
  [db file-id id]
  (if-let [request (snapshot-params (object-of db file-id id))]
    (take-snapshot db file-id id request)
    db))

(flow/reg-event ::refresh-snapshot refresh-snapshot)
