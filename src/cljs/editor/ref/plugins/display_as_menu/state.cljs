(ns editor.ref.plugins.display-as-menu.state
  "The display-as menu of a reference to an item: with the caret in the
  mention of a board, doc or folder (a [:ref {:item-id id} \"Name\"] chip), a
  small menu offers to show it as a Workspace link (the chip), a Link (its
  address, as a link) or its Title (plain text). Original:
  editor.ref.plugins.display-as-menu.state (display-options-at-pos fvf: the
  options Workspace link, Link, Title and Embed; ref_display_as pdg).
  TODO(port): the Embed option, which shows the item in the doc as a nest
  block of its own."
  (:require [board.text.layout :as layout]
            [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [items.model :as model]
            [items.state :as items]
            [items.url :as url]
            [red.router :as router]
            [uni.flow :as flow]))

(def options
  "The ways to show the item: [kind label], in the menu's order."
  [[:workspace-link "Workspace link"] [:link "Link"] [:title "Title"]])

(defn ref-at
  "The mention of an item the caret `[block-id offset]` is in or at the end of in
  `content` (a block's inline content): {:start :end :item-id :marks}, or nil."
  [content offset]
  (loop [ls (seq (nodes/leaves content)) pos 0]
    (when-let [{:keys [text marks] :as l} (first ls)]
      (let [end (+ pos (count text))
            ref (some #(when (and (vector? %) (= :ref (first %)) (:item-id (second %))) %) marks)]
        (if (and ref (< pos offset) (<= offset end))
          {:start pos :end end :item-id (:item-id (second ref)) :marks marks :text text}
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

(defn choose
  "Shows the item of the mention the menu is on as `kind`."
  [db kind]
  (if-let [{:keys [vk editor-id block-id start end item-id marks]} (::at db)]
    (let [item (items/get-item db item-id)
          o (input/object db vk editor-id)]
      (if (or (nil? item) (nil? o) (= :workspace-link kind))
        (dissoc db ::at)
        (let [plain (filterv #(not (and (vector? %) (= :ref (first %)))) marks)
              title (or (not-empty (model/item-label item)) "untitled")
              leaf (case kind
                     :link (let [u (address item)] {:text u :marks (conj plain [:a {:href u}])})
                     :title {:text title :marks plain})
              content (input/block-content o block-id)
              ls (nodes/leaves content)
              [before rest-ls] (nodes/split-leaves ls start)
              [_ after] (nodes/split-leaves rest-ls (- end start))
              o' (assoc-in o [:data :content block-id :content] (nodes/build (concat before [leaf] after)))]
          (-> (input/save-object (input/before-edit db o nil) vk o')
              (dissoc ::at)
              (assoc ::input/caret [block-id (+ start (count (:text leaf)))])))))
    db))

(flow/reg-event ::choose choose)
