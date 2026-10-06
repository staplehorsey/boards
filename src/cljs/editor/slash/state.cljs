(ns editor.slash.state
  "The block menu a doc offers when \"/\" is typed in an empty block: the
  block types to turn it into, narrowed by what is typed after the slash.
  Original: the insert-block (slash menu) plugin of the page editor.
  TODO(port): tables, embeds, boards and the other items below Toggle list
  in the original's menu."
  (:require [board.text.layout :as layout]
            [clojure.string :as str]
            [editor.core.views.input :as input]
            [editor.plugin.behavior :as behavior]
            [editor.plugin.hooks :as hooks]
            [items.state :as items]
            [uni.flow :as flow]))

(def plugin {:id :editor.slash.state/plugin})

(def kinds
  "The block types of the menu: id, title, icon, shortcut."
  [[:p "Paragraph" :text-paragraph-20 ["Ctrl" "\\"]]
   [:h1 "Heading 1" :text-h1-20 ["#"]]
   [:h2 "Heading 2" :text-h2-20 ["##"]]
   [:h3 "Heading 3" :text-h3-20 ["###"]]
   [:ul "Bulleted list" :text-list-unordered-20 ["*"]]
   [:ol "Numbered list" :text-list-ordered-20 ["1."]]
   [:checklist "Checklist" :text-checklist-20 ["_"]]
   [:code-block "Code" :text-code-20 ["```"]]
   [:callout "Callout" :text-callout-20 nil]
   [:quote "Quote" :text-blockquote-20 ["Ctrl" ">"]]
   [:togglelist "Toggle list" :text-list-toggle-20 nil]
   [:section-divider "Section divider" :divider-dashed-20 ["***"]]
   [:line-divider "Line divider" :divider-solid-20 ["---"]]])

(def menu
  "What the menu is made of: the :block-kinds that turn the block into a block
  type (they are also the block types of the board's bar menus)."
  {:block-kinds [:p :h1 :h2 :h3 :ul :ol :checklist :code-block]})

(defn- page? [db editor-id]
  (= :page (get-in (items/get-item db editor-id) [:data :file-type])))

(defn- caret-block [db]
  (let [c (input/caret db)] (when (vector? c) (first c))))

(defn matches
  "The kinds whose title has `query`."
  [query]
  (let [q (str/lower-case (or query ""))]
    (filterv (fn [[_ title]] (str/includes? (str/lower-case title) q)) kinds)))

(flow/reg-sub ::open (fn [db] (::open db)))

(defn query-of
  "What is typed after the slash in the menu's block."
  [db {:keys [editor-id block-id]}]
  (let [o (items/get-item db editor-id)
        text (some-> (get-in o [:data :content block-id]) layout/block-text)]
    (when (and text (str/starts-with? text "/")) (subs text 1))))

(defmethod hooks/on-content-changed-hook :editor.slash.state/plugin
  ;; The menu opens on a slash typed in an empty block, and goes when the
  ;; block no longer starts with one.
  [db _plugin editor-id & _]
  (if-not (page? db editor-id)
    db
    (let [open (::open db)
          bid (caret-block db)
          o (items/get-item db editor-id)
          text (some-> (get-in o [:data :content bid]) layout/block-text)]
      (cond
        (and open (= bid (:block-id open)) (some? (query-of db open)))
        (update-in db [::open :selected] #(min (or % 0) (max 0 (dec (count (matches (query-of db open)))))))
        (and (= "/" text) (= :p (get-in o [:data :content bid :tag])))
        (assoc db ::open {:editor-id editor-id :block-id bid :selected 0})
        open (dissoc db ::open)
        :else db))))

(defn close [db] (dissoc db ::open))

(flow/reg-event ::close close)

(defn move [db delta]
  (if-let [open (::open db)]
    (let [n (count (matches (query-of db open)))]
      (if (pos? n) (assoc-in db [::open :selected] (mod (+ (:selected open) delta) n)) db))
    db))

(flow/reg-event ::move move)

(defn choose
  "Turns the menu's block into the kind `kind-id` (the selected one when
  nil), its slash text gone."
  [db vk kind-id]
  (if-let [{:keys [editor-id block-id selected] :as open} (::open db)]
    (let [kind (or kind-id (first (nth (matches (query-of db open)) selected nil)))
          o (input/object db vk editor-id)]
      (if (and kind o)
        (let [db (input/before-edit db o nil [[block-id 1] [block-id 1]])
              block (get-in o [:data :content block-id])
              block (-> block
                        (assoc :content [])
                        (dissoc :checked? :quote-level :callout-level :deco)
                        (merge (case kind
                                 :callout {:tag :p :callout-level 1}
                                 :quote {:tag :p :quote-level 1}
                                 :code-block {:tag :code-block :indent 0 :syntax :auto}
                                 (:h1 :h2 :h3) {:tag kind :indent 0}
                                 :checklist {:tag :checklist :checked? false}
                                 :section-divider {:tag :divider}
                                 :line-divider {:tag :divider :deco :line}
                                 {:tag kind})))
              o (assoc-in o [:data :content block-id] block)
              divider? (= :divider (:tag block))
              new-id (random-uuid)
              ;; A divider has no text: the caret goes to a new paragraph after it.
              o (if divider?
                  (-> (input/split-at o [block-id 0] new-id)
                      (assoc-in [:data :content new-id] (-> (get-in (input/split-at o [block-id 0] new-id) [:data :content new-id])
                                                            (assoc :tag :p) (dissoc :deco))))
                  o)]
          (-> (input/save-object db vk o)
              (dissoc ::open)
              (assoc ::input/caret [(if divider? new-id block-id) 0])))
        (dissoc db ::open)))
    db))

(flow/reg-event ::choose choose)

(defn- on-key [f]
  (fn [_plugin {:keys [vk caret-after!]} ^js e]
    (when (::open @flow/app-db)
      (.preventDefault e)
      (f vk caret-after!)
      true)))

(defmethod behavior/on-key-down-shared [:editor.slash.state/plugin "arrowdown"] [p ctx e]
  ((on-key (fn [_ _] (flow/dispatch ::move 1))) p ctx e))
(defmethod behavior/on-key-down-shared [:editor.slash.state/plugin "arrowup"] [p ctx e]
  ((on-key (fn [_ _] (flow/dispatch ::move -1))) p ctx e))
(defmethod behavior/on-key-down-shared [:editor.slash.state/plugin "escape"] [p ctx e]
  ((on-key (fn [_ _] (flow/dispatch ::close))) p ctx e))
(defmethod behavior/on-key-down-shared [:editor.slash.state/plugin "enter"] [p ctx e]
  ((on-key (fn [vk caret-after!]
             (flow/dispatch-sync ::choose vk nil)
             (caret-after!)))
   p ctx e))
