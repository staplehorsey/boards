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

(defn- link-mark
  "The link mark to `href`; `display` (:url, :title) says how the link is shown."
  [href display]
  [:a (cond-> {:href href :enrich-status :enriched} display (assoc :display display))])

(defn- link-href [leaf]
  (some #(when (= :a (nodes/mark-key %)) (:href (second %))) (:marks leaf)))

(defn href-at
  "The address the text from `anchor` to `focus` is linked to (the first link in
  it; at a caret, the link it is in), or nil. Original: the link menu's initial url."
  [o anchor focus]
  (if (= anchor focus)
    (let [[id off] anchor
          content (get-in o [:data :content id :content])
          [before after] (nodes/split-leaves (nodes/leaves content) off)]
      (or (some-> (peek before) link-href) (some-> (first after) link-href)))
    (let [[start end] (input/ordered o anchor focus)]
      (some (fn [[id from to]]
              (some link-href (nodes/slice (get-in o [:data :content id :content]) from to)))
            (upd/segments o start end)))))

(defn link-run
  "[from to] of the run of text around `off` in `content` linked to one address."
  [content off]
  (let [spans (second (reduce (fn [[at out] leaf]
                                (let [n (count (:text leaf))]
                                  [(+ at n) (conj out {:from at :to (+ at n) :href (link-href leaf)})]))
                              [0 []] (nodes/leaves content)))
        i (or (first (keep-indexed (fn [i {:keys [from to href]}] (when (and href (< from off) (<= off to)) i)) spans))
              (first (keep-indexed (fn [i {:keys [from to href]}] (when (and href (<= from off) (< off to)) i)) spans)))]
    (when i
      (let [{:keys [href]} (nth spans i)
            same? #(= href (:href (nth spans %)))
            lo (loop [j i] (if (and (pos? j) (same? (dec j))) (recur (dec j)) j))
            hi (loop [j i] (if (and (< (inc j) (count spans)) (same? (inc j))) (recur (inc j)) j))]
        [(:from (nth spans lo)) (:to (nth spans hi))]))))

(defn remove-link
  "The text from `anchor` to `focus` without its link (at a caret, the link the
  caret is in). Original: the link menu's Remove link, which sets the link to nil."
  [db vk object-id anchor focus]
  (if-let [o (input/object db vk object-id)]
    (let [db (input/before-edit db o nil)
          unlink (fn [o id from to] (update-in o [:data :content id :content] #(nodes/set-mark % from to :a false)))
          o (if (= anchor focus)
              (let [[id off] anchor]
                (if-let [[from to] (link-run (get-in o [:data :content id :content]) off)]
                  (unlink o id from to)
                  o))
              (let [[start end] (input/ordered o anchor focus)]
                (reduce (fn [o [id from to]] (unlink o id from to)) o (upd/segments o start end))))]
      (input/save-object db vk o))
    db))

(flow/reg-event ::remove-link remove-link)

(defn insert-link
  "Links the selection from `anchor` to `focus` to `href`, or, at a caret,
  inserts `href` as linked text; the caret ends after it. `display` (:url for a
  pasted address) says how the link is shown (the display-as menu is for those).
  Original: insert-link (wKd) with link-selection (iKd)."
  [db vk object-id href anchor focus & [display]]
  (if-let [o (input/object db vk object-id)]
    (let [db (input/before-edit db o nil)]
      (if (= anchor focus)
        (let [[id off] anchor
              marks (conj (vec (input/marks-for db o anchor)) (link-mark href display))
              o (input/insert-at o anchor href marks)]
          (-> (input/save-object db vk o)
              (dissoc ::input/pending-marks)
              (assoc ::input/caret [id (+ off (count href))])))
        (let [[start end] (input/ordered o anchor focus)
              o (reduce (fn [o [id from to]]
                          (update-in o [:data :content id :content]
                                     #(-> (nodes/set-mark % from to :a false)
                                          (nodes/set-mark from to (link-mark href display) true))))
                        o (upd/segments o start end))]
          (-> (input/save-object db vk o)
              ;; Original: collapse-to-right.
              (assoc ::input/caret end)))))
    db))

