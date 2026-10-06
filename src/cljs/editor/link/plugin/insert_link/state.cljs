(ns editor.link.plugin.insert-link.state
  "The link menu of the editor (defmod-shift-u, the bar's Add link): it
  keeps the selection it opened on, and confirming links that selection.
  Original: editor.link.plugin.insert-link.state."
  (:require [clojure.string :as str]
            [editor.link.state :as link]
            [uni.flow :as flow]))

(flow/reg-sub ::menu (fn [db _ object-id] (get-in db [::menus object-id])))

(flow/reg-sub ::override-contextbar?
              ;; The board's bar gives way to the link menu. Original: $Md.
              (fn [db _] (boolean (seq (::menus db)))))

(defn open
  "Opens the link menu on the selection from `anchor` to `focus`. Original: ES."
  [db object-id anchor focus]
  (assoc-in db [::menus object-id] {:last-selection {:anchor anchor :focus focus}}))

(flow/reg-event ::open open)

(defn teardown
  "Original: eNd."
  [db object-id]
  (update db ::menus dissoc object-id))

(flow/reg-event ::teardown teardown)

(defn cancel
  "Original: fNd."
  [db object-id]
  (teardown db object-id))

(flow/reg-event ::cancel cancel)

(defn confirm
  "Links the menu's selection to `url`. Original: gNd."
  [db vk object-id url]
  (let [{:keys [anchor focus]} (get-in db [::menus object-id :last-selection])]
    (cond-> (teardown db object-id)
      (and anchor (seq (str/trim url)))
      (link/insert-link vk object-id (link/normalize-href url) anchor focus))))

(flow/reg-event ::confirm confirm)

(defn remove-link
  "Takes the link off the menu's selection. Original: the menu's Remove link (gNd with nil)."
  [db vk object-id]
  (let [{:keys [anchor focus]} (get-in db [::menus object-id :last-selection])]
    (cond-> (teardown db object-id)
      anchor (link/remove-link vk object-id anchor focus))))

(flow/reg-event ::remove-link remove-link)
