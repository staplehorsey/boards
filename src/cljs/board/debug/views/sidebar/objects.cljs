(ns board.debug.views.sidebar.objects
  "The debug sidebar's Objects tab: the selected objects, one card each (its type and id, its :data
  and what it draws), buttons to go back and forward through what was selected, and to select
  everything, objects by their ids or all of a type; with nothing selected, the board's health
  check (orphaned children and cycles of parents, board.debug.state.health).
  Original: board.debug.views.sidebar.objects (Zsh: the tab, Wsh: the selection history, Ysh: nothing
  selected, Qsh: an object's card, Ish: a value of its data by path, Msh: its rendering, esh: the
  health check; main.js:326152-327270, 496872)."
  (:require [board.debug.state.health :as health]
            [board.debug.views.sidebar.components :as c]
            [board.object.state.upd :as upd]
            [board.selection.state :as selection]
            [items.state]
            [cljs.reader :as reader]
            [clojure.string :as str]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn- select! [vk ids] (flow/dispatch ::selection/set-selected-object-ids vk (set ids)))

(defn- history
  "The selection history: `back` and `forward` hold what was selected before and after what is now.
  Original: Wsh."
  [vk selected back-fwd]
  (let [now (set selected)
        {:keys [current]} @back-fwd]
    ;; The selection changed (not through these buttons): what was selected goes back.
    (when (not= (seq now) (seq current))
      (swap! back-fwd #(-> % (update :back conj current) (assoc :current now :forward []))))
    (let [step! (fn [from to]
                  (when-let [target (peek (get @back-fwd from))]
                    (swap! back-fwd #(-> % (update from pop) (update to conj (:current %)) (assoc :current target)))
                    (select! vk target)))]
      [:div {:style {:display :inline-flex :gap "2px"}}
       [c/button {:title "Previous selection" :disabled? (empty? (:back @back-fwd)) :on-click #(step! :back :forward)} "<"]
       [c/button {:title "Next selection" :disabled? (empty? (:forward @back-fwd)) :on-click #(step! :forward :back)} ">"]])))

(defn- value-at
  "The value of `object` at the path the text names (\":data :style :color\"), or ::none."
  [object path-text]
  (try (let [path (reader/read-string (str "[" path-text "]"))]
         (if (vector? path) (get-in object path ::none) ::none))
       (catch :default _ ::none)))

(defn- data-path [vk object]
  (r/with-let [path (r/atom ":data :style :color")
               text (r/atom nil)]
    (let [v (value-at object @path)]
      [:div {:style {:margin "4px 0"}}
       [:div "path"]
       [:input {:type :text :value @path :style {:width "100%" :box-sizing :border-box}
                :on-change #(reset! path (.. % -target -value))}]
       [:div "val " [:code {:style {:font-size "11px"}} (if (= ::none v) "—" (pr-str v))]]
       [:textarea {:value (or @text "") :rows 2 :style {:width "100%" :box-sizing :border-box}
                   :on-change #(reset! text (.. % -target -value))}]
       [c/button {:disabled? (or (= ::none v) (str/blank? @path))
                  :on-click (fn []
                              (let [p (reader/read-string (str "[" @path "]"))
                                    new (if (str/blank? @text) nil (try (reader/read-string @text) (catch :default _ ::none)))]
                                (when-not (= ::none new)
                                  (flow/dispatch ::upd/update-object-f (:item-id object)
                                                 (if (nil? new) #(update-in % (pop p) dissoc (peek p)) #(assoc-in % p new))))))}
        "set"]])))

(def ^:private noisy [:gfx :rgfx :overlay-gfx])

(defn- card
  "The card of one selected object. Original: Qsh."
  [vk object only?]
  (r/with-let [open (r/atom only?)]
    (let [{:keys [item-id data]} object]
      [:div {:style {:border (str "1px solid " c/border) :border-radius "4px" :margin "6px 0" :padding "4px 6px"}}
       [:div {:style {:cursor :pointer :user-select :none} :on-click #(swap! open not)}
        (if @open "▾ " "▸ ") [:strong (name (or (:object-type data) :object))] " "
        [c/uuid-preview vk item-id]]
       (when @open
         [:div
          [:div {:style {:font-size "12px" :color c/fg-subtle}}
           "parent " (if-let [p (:parent-object-id data)] [c/uuid-preview vk p] "—")
           (when-let [r (:rect data)] (str "   " (js/Math.round (:width r)) " x " (js/Math.round (:height r))
                                           " @ " (js/Math.round (:x r)) ", " (js/Math.round (:y r))))]
          [data-path vk object]
          [c/data-viewer ":data" (apply dissoc data noisy) {:open? true}]
          (for [k noisy :when (contains? data k)]
            ^{:key k} [c/data-viewer (str k) (get data k) {}])])])))

(defn- object-type-picker [vk objects]
  [:select {:value "" :on-change (fn [e]
                                    (let [t (keyword (.. e -target -value))]
                                      (when (seq (name t))
                                        (select! vk (map :item-id (filter #(= t (get-in % [:data :object-type])) objects))))))}
   [:option {:value ""} "All of type .."]
   (for [t (sort (distinct (keep #(get-in % [:data :object-type]) objects)))]
     ^{:key t} [:option {:value (name t)} (str t)])])

(defn- id-list [vk ids]
  (for [id ids] ^{:key id} [:div [c/uuid-preview vk id]]))

(defn- health-check
  "Original: esh with bsh (Orphaned Children) and csh (Children Cycles)."
  [vk]
  (let [file-id (:file-id vk)
        orphans (<sub ::health/orphaned-children-ids file-id)
        cycles (<sub ::health/children-cycles file-id)]
    [c/section "Health Check"
     [:h4 {:style {:margin "4px 0"}} "Orphaned Children"]
     (if (seq orphans)
       [:div
        [:p "These objects have a " [:code "parent-object-id"] " but the parent doesn't exist."]
        [:p "As a result, they are not visible on the board, but are still selectable by drag-selecting."]
        [:p "Either unset the " [:code "parent-object-id"] " or delete the object."]
        (id-list vk orphans)]
       [:p {:style {:color c/fg-subtle}} "No orphaned children"])
     [:h4 {:style {:margin "8px 0 4px"}} "Children Cycles"]
     (if (seq cycles)
       [:div
        [:p "These objects are involved in a " [:code "parent-object-id"] " cycle."]
        [:p "As a result, they are not visible on the board, and could cause the app to hang."]
        [:p "If possible, determine the outermost object and unset its " [:code "parent-object-id"] ". Or, unset the "
         [:code "parent-object-id"] " of all objects in the cycle."]
        (for [[i ids] (map-indexed vector cycles)]
          ^{:key i} [:div [:h5 {:style {:margin "4px 0"}} (str "Cycle " (inc i) " (" (count ids) " objects)")] (id-list vk ids)])]
       [:p {:style {:color c/fg-subtle}} "No children cycles"])]))

(defn nothing-selected
  "What the tab shows with no object selected. Original: Ysh."
  [vk objects]
  [:div
   [:div {:style {:padding "8px 12px" :color c/fg-subtle}} "Select items on the board to inspect."]
   [c/section "Select"
    [c/button {:on-click #(select! vk (map :item-id (remove (fn [o] (get-in o [:data :locked])) objects)))} "Everything"]
    [c/button {:on-click #(when-let [text (js/prompt "Enter object IDs separated by whitespace")]
                            (let [ids (keep (fn [s] (try (uuid s) (catch :default _ nil))) (str/split (str/trim text) #"\s+"))]
                              (js/console.log "Selecting parsed IDs: " (clj->js (map str ids)))
                              (select! vk ids)))}
     "By ID"]
    [object-type-picker vk objects]]
   [health-check vk]])

(defn objects-tab
  "The tab for board viewport `vk`. Original: Zsh."
  [vk]
  (r/with-let [back-fwd (r/atom {:back [] :forward [] :current #{}})]
    (let [selected (<sub ::selection/selected-objects vk)
          objects (filter #(and (= :object (:item-type %)) (not (:deleted %)))
                          (vals (<sub :items.state/parent-children (:file-id vk))))
          n (count selected)]
      [:div
       [:div {:style {:display :flex :align-items :center :gap "6px" :padding "8px 12px" :border-bottom (str "1px solid " c/border)}}
        [history vk (map :item-id selected) back-fwd]
        [:span (str n " selected")]
        [:span {:style {:flex 1}}]
        (when (pos? n)
          [:<>
           [c/button {:title "Log all the selected objects to the console" :on-click #(js/console.log (clj->js selected))} "Log All"]
           [c/button {:title "Unselect" :on-click #(flow/dispatch ::selection/unselect-objects vk)} "x"]])]
       (if (zero? n)
         [nothing-selected vk objects]
         [:div {:style {:padding "0 12px"}}
          (for [o selected] ^{:key (:item-id o)} [card vk o (= 1 n)])])])))
