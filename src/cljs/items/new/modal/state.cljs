(ns items.new.modal.state
  "The create-new modal: what to create and where. Original:
  items.new.modal.state (Eae-rbe, main.js:236615-236760, 458140-458190) and
  the location and title it keeps (d4d-p4d, main.js:235894-235945).

      {::root {:location-id id        ; where the new item goes (dU)
               :title string          ; what it is called, if chosen (ho)
               :selected-option-idx n}}  ; -1 is the location button

  Only the base screen is ported; From template... opens board.template's
  browser."
  (:require [ai.chat.state]
            [app.root.state :as root]
            [board.template.state]
            [items.new.state.actions]
            [items.state :as items]
            [items.state.access]
            [items.state.select]
            [uni.flow :as flow]
            [workspace.state.get]))

(def modal-id
  "Original: y9d."
  :simple-create-new)

(flow/reg-sub ::modal-open? (fn [modal-view-id] (= modal-id modal-view-id)) [:app.root.state/modal-view-id])

(flow/reg-sub ::root ::root)
(flow/reg-sub ::title :title [::root])
(flow/reg-sub ::location-id :location-id [::root])
(flow/reg-sub ::location identity [:items.state/item [::location-id]])

(defn show-modal
  "Shows the modal over a fresh state. Original: Iae (show-modal)."
  [db {:keys [title location-id]}]
  (-> (assoc db ::root {:title title :location-id location-id})
      (root/set-modal-view modal-id)))

(defn set-location-id
  "Original: j4d."
  [db location-id]
  (assoc-in db [::root :location-id] location-id))

(flow/reg-event ::set-location-id set-location-id)

(defn teardown
  "Closes the modal and forgets its state. Original: Kae."
  [db]
  (-> (root/close-modal db modal-id)
      (dissoc ::root)))

(flow/reg-event ::teardown teardown)

;; ---------------------------------------------------------------------------
;; Options

(flow/reg-event ::go-to-template-screen
                ;; The template browser takes the modal's place; a template becomes a new board.
                (fn [db {:keys [parent-id]}]
                  (root/set-modal-view db :board.template.state/template-dialog {:source :new-from-template :parent-id parent-id})))

(flow/reg-sub ::options
              ;; Original: abe. Separators come before Doc, Ask agent... and Folder;
              ;; Ask agent... only where the agent is (ask-agent-available?).
              (fn [{:keys [location ask-agent?]}]
                (filterv some?
                         [{:title "Board" :kind :board :icon :file-outline-board-20 :shortcut "b"
                           :color "var(--us-fg-icon-purple-bafc8056)" :event :items.new.state.actions/new-board}
                          {:title "Doc" :kind :doc :icon :file-doc-outline-2-20 :shortcut "d" :separator? true
                           :color "var(--us-fg-icon-blue-24547e4b)" :event :items.new.state.actions/new-doc}
                          (when ask-agent?
                            {:title "Ask agent..." :kind :ask-agent :icon :ask-ai-outline-20 :shortcut "a" :separator? true
                             :event :ai.chat.state/ask-agent})
                          {:title "From template..." :kind :template :icon :template-20 :shortcut "t"
                           :event ::go-to-template-screen}
                          {:title "Folder" :kind :folder :icon :folder-outline-20 :shortcut "f" :separator? true
                           :event :items.new.state.actions/new-folder}
                          (when-not (= :multipage (:item-type location))
                            {:title "Tabbed folder" :kind :tabbed-folder :icon :folder-outline-tabbed-20 :shortcut "o"
                             :event :items.new.state.actions/new-tabbed-folder})]))
              {:location [::location] :ask-agent? [:ai.chat.state/ask-agent-available?]})

(flow/reg-sub ::selected-option-idx #(or (:selected-option-idx %) 0) [::root])
(flow/reg-sub ::selected-option-idx? = [::selected-option-idx])
(flow/reg-sub ::selected-option (fn [{:keys [options idx]}] (get options idx))
              {:options [::options] :idx [::selected-option-idx]})

(defn set-selected-option-idx
  "Original: mbe."
  [db idx]
  (assoc-in db [::root :selected-option-idx] idx))

(flow/reg-event ::set-selected-option-idx set-selected-option-idx)

(defn select-adjacent-option
  "Moves the selection `delta` places, around through the location button
  (index -1). Original: pbe."
  [db delta]
  (let [n (count (flow/sub db ::options))
        idx (flow/sub db ::selected-option-idx)]
    (set-selected-option-idx db (dec (mod (+ idx 1 delta) (inc n))))))

(flow/reg-event ::select-adjacent-option select-adjacent-option)

(defn trigger-option
  "Creates what the option is for, in the location, and closes the modal.
  Original: Lae."
  [db event]
  (if-let [parent-id (flow/sub db ::location-id)]
    (-> (flow/apply-event db event {:from modal-id :parent-id parent-id})
        teardown)
    db))

(flow/reg-event ::trigger-option trigger-option)

(defn trigger-selected-option
  "Original: qbe."
  [db]
  (if-let [{:keys [event]} (flow/sub db ::selected-option)]
    (trigger-option db event)
    db))

(flow/reg-event ::trigger-selected-option trigger-selected-option)

(defn default-location
  "Where a new item goes when the button didn't say: the open folder or
  section if it can be written to, else the open file's parent if that can,
  else the private section. Original: xbe (inside MV)."
  [db]
  (let [open (items/get-item db (flow/sub db :items.state.select/item-id))
        parent (items/get-item db (:parent-id open))
        private (:private-section-id (flow/sub db :workspace.state.get/active-workspace))
        writable? #(and % (flow/sub db :items.state.access/can-write-content? (:item-id %)))]
    (cond
      (and (contains? #{:section :folder :multipage} (:item-type open)) (writable? open)) (:item-id open)
      (and (contains? #{:file} (:item-type open)) (writable? parent)) (:item-id parent)
      :else private)))
