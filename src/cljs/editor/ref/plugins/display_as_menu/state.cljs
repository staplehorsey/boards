(ns editor.ref.plugins.display-as-menu.state
  "The display-as menu of a reference to an item: with the caret in the
  mention of a board, doc or folder (a [:ref {:item-id id} \"Name\"] chip), a
  small menu offers to show it as a Workspace link (the chip), a Link (its
  address, as a link) or its Title (plain text). Original:
  editor.ref.plugins.display-as-menu.state (display-options-at-pos fvf: the
  options Workspace link, Link, Title and Embed; ref_display_as pdg). Embed
  takes the mention out and shows the item in the doc as an embed block of its
  own (editor.embed.views): in the mention's block when the mention was all
  of it, else after it.
  The same menu serves a pasted link to a web address (a link with a :display:
  :url, or :title once it shows the page's title): View as URL, View as title (the page's title, from
  the server's link.enrich) and View as card (a link card, an embed block).
  Original: editor.link.plugin.display-as-menu."
  (:require [app.api :as api]
            [board.text.layout :as layout]
            [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [items.model :as model]
            [items.state :as items]
            [items.url :as url]
            [red.router :as router]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def options
  "The ways to show the item a mention names: [kind label], in the menu's order."
  [[:workspace-link "Workspace link"] [:link "Link"] [:title "Title"] [:embed "Embed"]])

(def link-options
  "The ways to show a link to a web address."
  [[:url "View as URL"] [:title "View as title"] [:card "View as card"]])

(defn options-of
  "The options of the menu at `at` (what `ref-at` found)."
  [at]
  (if (= :link (:kind at)) link-options options))

(defn current-option
  "The option the item or link `at` is shown as now."
  [at]
  (cond (not= :link (:kind at)) :workspace-link
        (= :title (:display at)) :title
        :else :url))

(defn- link-mark [marks]
  (some #(when (and (vector? %) (= :a (first %)) (:href (second %))) %) marks))

(defn ref-at
  "The mention of an item, or the link to a web address shown as its address
  (or as the page's title), the caret `[block-id offset]` is in or at the end
  of in `content` (a block's inline content): {:kind :start :end :marks
  :item-id | :href}, or nil."
  [content offset]
  (loop [ls (seq (nodes/leaves content)) pos 0]
    (when-let [{:keys [text marks]} (first ls)]
      (let [end (+ pos (count text))
            ref (some #(when (and (vector? %) (= :ref (first %)) (:item-id (second %))) %) marks)
            link (link-mark marks)
            shown (when link (let [{:keys [href display]} (second link)] (when display href)))]
        (if (and (< pos offset) (<= offset end) (or ref shown))
          (cond-> {:start pos :end end :marks marks :text text :kind (if ref :ref :link)}
            ref (assoc :item-id (:item-id (second ref)))
            (and (not ref) shown) (assoc :href shown :display (:display (second link))))
          (recur (next ls) end))))))

(flow/reg-sub ::at (fn [db] (::at db)))

(defn selection-changed
  "The selection of editor `editor-id` moved (from `anchor` to `focus`, each
  [block-id offset]) or the text changed: the menu is open while the caret is
  in the mention of an item."
  [db editor-id vk anchor focus]
  (let [caret (when (and (vector? anchor) (= anchor focus)) anchor)
        o (when caret (input/object db vk editor-id))
        at (when o (when-let [r (ref-at (input/block-content o (first caret)) (second caret))]
                     (assoc r :editor-id editor-id :vk vk :block-id (first caret))))]
    (if at (assoc db ::at at) (dissoc db ::at))))

(defn- address [item]
  (str (some-> js/globalThis .-location .-origin) (router/path (url/labeled-route item {}))))

(defn- embed
  "`db` with the mention or link at `start`-`end` of block `block-id` taken out
  and `what` ({:item-id id} or {:url address}) embedded: the block becomes the
  embed when nothing else is in it, else a new embed block comes after it."
  [db vk o block-id start end what]
  (let [ls (nodes/leaves (input/block-content o block-id))
        [before rest-ls] (nodes/split-leaves ls start)
        [_ after] (nodes/split-leaves rest-ls (- end start))
        left (concat before after)
        block (get-in o [:data :content block-id])
        o' (if (every? (comp empty? :text) left)
             (assoc-in o [:data :content block-id] (assoc what :tag :embed :idx (:idx block) :content []))
             (let [blocks (input/sorted-blocks o)
                   i (input/block-index blocks block-id)
                   idx (str-index/key-between (:idx block) (some-> (get blocks (inc i)) val :idx))]
               (-> o
                   (assoc-in [:data :content block-id :content] (nodes/build left))
                   (assoc-in [:data :content (random-uuid)] (assoc what :tag :embed :idx idx :content [])))))]
    (-> (input/save-object (input/before-edit db o nil) vk o')
        (dissoc ::at)
        (assoc ::input/caret [block-id 0]))))

(defn- replace-run
  "Block `block-id` of `o` with the text from `start` to `end` replaced by `leaf`."
  [o block-id start end leaf]
  (let [ls (nodes/leaves (input/block-content o block-id))
        [before rest-ls] (nodes/split-leaves ls start)
        [_ after] (nodes/split-leaves rest-ls (- end start))]
    (assoc-in o [:data :content block-id :content] (nodes/build (concat before [leaf] after)))))

(defn- choose-item
  "Shows the item of the mention the menu is on as `kind`."
  [db {:keys [vk editor-id block-id start end item-id marks]} kind]
  (let [item (items/get-item db item-id)
        o (input/object db vk editor-id)]
    (cond
      (or (nil? item) (nil? o) (= :workspace-link kind))
      (dissoc db ::at)

      (= :embed kind)
      (embed db vk o block-id start end {:item-id item-id})

      :else
      (let [plain (filterv #(not (and (vector? %) (= :ref (first %)))) marks)
            title (or (not-empty (model/item-label item)) "untitled")
            leaf (case kind
                   :link (let [u (address item)] {:text u :marks (conj plain [:a {:href u}])})
                   :title {:text title :marks plain})]
        (-> (input/save-object (input/before-edit db o nil) vk (replace-run o block-id start end leaf))
            (dissoc ::at)
            (assoc ::input/caret [block-id (+ start (count (:text leaf)))]))))))

(defn- link-leaf
  "The leaf of a link to `href` shown as `text` (`display` :title for a title)."
  [marks href text display]
  (let [plain (filterv #(not (and (vector? %) (= :a (first %)))) marks)]
    {:text text :marks (conj plain [:a (cond-> {:href href :enrich-status :enriched} display (assoc :display display))])}))

(defn set-link-text
  "The link to `href` in block `block-id` of doc `editor-id` shows `text`."
  [db vk editor-id block-id href text display]
  (if-let [o (input/object db vk editor-id)]
    (if-let [{:keys [start end marks]} (some (fn [off] (let [r (ref-at (input/block-content o block-id) off)]
                                                        (when (and r (= :link (:kind r)) (= href (:href r))) r)))
                                              (range 1 (inc (count (nodes/text (input/block-content o block-id))))))]
      (-> (input/save-object (input/before-edit db o nil) vk (replace-run o block-id start end (link-leaf marks href text display)))
          (assoc ::input/caret [block-id (+ start (count text))]))
      db)
    db))

(flow/reg-event ::set-link-text set-link-text)

(defn- choose-link
  "Shows the link the menu is on as `kind`: its address, the page's title (asked
  of the server) or a link card."
  [db {:keys [vk editor-id block-id start end href marks]} kind]
  (let [o (input/object db vk editor-id)]
    (cond
      (nil? o) (dissoc db ::at)

      (= :card kind)
      (embed db vk o block-id start end {:url href})

      (= :url kind)
      (-> (input/save-object (input/before-edit db o nil) vk (replace-run o block-id start end (link-leaf marks href href nil)))
          (dissoc ::at)
          (assoc ::input/caret [block-id (+ start (count href))]))

      :else
      (do (when (api/server-mode?)
            (-> (api/call! "link.enrich" {:url href})
                (.then (fn [{:keys [title]}]
                         (when (seq title) (flow/dispatch ::set-link-text vk editor-id block-id href title :title))))
                (.catch (fn [_] nil))))
          (dissoc db ::at)))))

(defn choose
  "Shows what the menu is on (the item a mention names, or a link) as `kind`."
  [db kind]
  (if-let [at (::at db)]
    (if (= :link (:kind at)) (choose-link db at kind) (choose-item db at kind))
    db))

(flow/reg-event ::choose choose)
