(ns editor.link.state
  "Links in the editor's text. Original: editor.link.state.
  Links are saved as enriched straight away; the page's title comes from the
  server's link.enrich (the link service's enrich) in the link menu."
  (:require [clojure.string :as str]
            [editor.core.model.nodes :as nodes]
            [editor.core.state.upd :as upd]
            [editor.core.views.input :as input]
            [uni.flow :as flow]))

(defn normalize-href
  "`url` with a scheme (http:// when it has none)."
  [url]
  (let [url (str/trim url)]
    (if (re-find #"^[a-zA-Z][a-zA-Z0-9+.-]*:" url) url (str "http://" url))))

(defn url-like?
  "Whether `text` reads as a web address: with a scheme, or a host with a dot."
  [text]
  (let [t (str/trim text)]
    (boolean (and (not (re-find #"\s" t))
                  (or (re-find #"^https?://[^/]+\.[^/]+" t)
                      (re-find #"^[^/:@]+\.[a-zA-Z]{2,}(/.*)?$" t))))))

(defn- link-mark [href] [:a {:href href :enrich-status :enriched}])

(defn insert-link
  "Links the selection from `anchor` to `focus` to `href`, or, at a caret,
  inserts `href` as linked text; the caret ends after it. Original:
  insert-link (wKd) with link-selection (iKd)."
  [db vk object-id href anchor focus]
  (if-let [o (input/object db vk object-id)]
    (let [db (input/before-edit db o nil)]
      (if (= anchor focus)
        (let [[id off] anchor
              marks (conj (vec (input/marks-for db o anchor)) (link-mark href))
              o (input/insert-at o anchor href marks)]
          (-> (input/save-object db vk o)
              (dissoc ::input/pending-marks)
              (assoc ::input/caret [id (+ off (count href))])))
        (let [[start end] (input/ordered o anchor focus)
              o (reduce (fn [o [id from to]]
                          (update-in o [:data :content id :content]
                                     #(-> (nodes/set-mark % from to :a false)
                                          (nodes/set-mark from to (link-mark href) true))))
                        o (upd/segments o start end))]
          (-> (input/save-object db vk o)
              ;; Original: collapse-to-right.
              (assoc ::input/caret end)))))
    db))

(flow/reg-event ::insert-link insert-link)
