(ns board.link.state
  "The link tool and adding links. Original: board.link.state (the :link
  pri-tool, main.js:460875-460900, and tmf, main.js:270810)."
  (:require [app.root.state :as root]
            [board.link.canvas]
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

;; The page's title and icon come from the server (links.enrich); without it the
;; link keeps its address and the fallback icon. Original: enrich-fail.
(flow/reg-event ::enrich-fail (fn [db & _] db))

(defmethod root/on-close-modal add-link-modal [db _]
  ;; Closing the popup any other way puts the tool down too.
  (if (= :link (:key (tool/active-pri-tool db))) (tool/unset-pri-tool db) db))
