(ns items.explorer.create.views
  "The row of big create buttons at the top of a folder page: new board,
  new doc, new folder, new tabbed folder. Original: Lni, Nni, Sni, Xni, Zni,
  hoi, ioi (main.js:354152-354420)."
  (:require [ai.chat.state]
            [app.pane.views :as pane-views]
            [common.button :as button]
            [common.hover :refer [hoverable]]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [file.state.create]
            [items.explorer.create.state]
            [items.new.state.actions]
            [reagent.core :as r]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- label
  "The label, with a short form when the button is narrow. Original: Jni."
  [label short-label after-label]
  [:span {:class (cx (css :display :flex :justify-content :center :align-items :center) "us-59800c24 us-7e79c5fb"
                     (css :font-weight 500)
                     (when (nil? short-label) [(css "@container (width<=160px)" {:display :none})]))}
   (if (some? short-label)
     [:<>
      [:span {:class [(css "@container (width<=160px)" {:display :none})]} label]
      [:span {:class (cx (css :display :none) [(css "@container (width<=160px)" {:display :inline})])} short-label]]
     label)
   after-label])

(defn big-button
  "A large create button: icon above a label. Original: $W.Lni."
  [{:keys [tooltip-props color btn-props after-label short-label icon-class hover-class] lbl :label ic :icon
    :or {color "var(--us-fg-on-color-31249f46)"}}]
  (r/with-let [hover (r/atom false)
               focused (r/atom false)
               pressed (r/atom false)]
    (let [hover-class (or hover-class (css :transform "translateY(-2px)"))]
      [tooltip (assoc tooltip-props :only-show-on-hover? true)
       [hoverable {:hover- hover :focused- focused :pressed- pressed}
        [button/button
         (merge (dissoc btn-props :class :style)
                {:class (cx (css :border-radius "6px")
                            (cond @pressed (css :box-shadow :none)
                                  @hover (css :box-shadow (v :shadow-subtle))
                                  :else (css :box-shadow (v :shadow-create-new)))
                            (when @hover hover-class)
                            (css :position :relative :flex-basis "200px" :flex-grow 1 :min-width "100px"
                                 :padding-inline "8px" :user-select :none)
                            (if @focused
                              (cx (css :outline-style :solid) "us-88790795 us-ae0ff006 us-dac1988d"
                                  (css :outline-offset "2px"))
                              (css :outline-style :none))
                            (css :transition "box-shadow,transform" :transition-duration ".1s,.2s"
                                 :transition-timing-function "ease-in-out,ease-in-out" :will-change :transform)
                            (:class btn-props))
                 :style (merge {:color color} (:style btn-props))
                 :aria-label lbl})
         [:div {:class (css :display :flex :flex-direction :column :gap "10px" :height "100%" :width "100%"
                            :justify-content :center :align-items :center :container-type :inline-size
                            :text-align :center)}
          [icon {:icon ic :class (cx (css :color "currentColor") icon-class)}]
          [label lbl short-label after-label]]
         (when @hover [:div {:class (css :height "4px")}])]]])))

(defn- create-button
  "Original: Nni."
  [{:keys [disabled? tooltip tooltip-props label] :as props}]
  [big-button (-> (dissoc props :tooltip :tooltip-props)
                  (assoc :tooltip-props (when (and tooltip (not disabled?))
                                          (merge {:tooltip tooltip :alignment :bottom :distance 10} tooltip-props)))
                  (update :btn-props #(merge {:aria-label label :disabled? disabled?} %))
                  (update-in [:btn-props :class] #(cx (css :height "100px" :max-width "200px") %)))])

(def ^:private file-meta
  "Original: file.model/file-meta (Pni) :name, and Ini (icon) and Qni (color)."
  {:board {:name "Board" :icon :new-board-40 :class (css :background-color (v :bg-create-new-board))}
   :page {:name "Doc" :icon :new-doc-40 :class (css :background-color (v :bg-create-new-doc))}})

(defn- new-file-button
  "Original: Sni."
  [{:keys [disabled? file-type btn-props on-click parent-id] :as props}]
  (let [{:keys [name icon class]} (file-meta file-type)]
    [create-button (merge {:label (str "+ New " name) :short-label (str "+ " name) :icon icon :active? true}
                          (dissoc props :parent-id :file-type :btn-props :on-click)
                          {:btn-props (merge {:id (str "new-file-" (cljs.core/name file-type))
                                              :disabled? disabled?
                                              :class (cx (css :cursor :pointer) class)
                                              :on-click (or on-click
                                                            #(flow/dispatch :file.state.create/create-file-in parent-id file-type nil
                                                                            {:from :folder-banner}))}
                                             btn-props)})]))

(defn- new-folder-button
  "Original: Xni."
  [{:keys [disabled? btn-props on-click parent-id event] :as props}]
  [create-button (merge (dissoc props :parent-id :btn-props :event-handler :on-click :event)
                        {:btn-props (merge {:disabled? disabled?
                                            :class (css :background-color (v :bg-create-new-folder))
                                            :on-click (or on-click
                                                          (if event
                                                            #(flow/dispatch-sync event {:parent-id parent-id :from :folder-banner})
                                                            (fn [] nil)))}
                                           btn-props)})])

(defn- ask-agent-button
  "\"+ Ask agent\": the agent panel, to make something in this folder.
  Original: Yni."
  [{:keys [parent-id disabled? tooltip btn-props]}]
  [create-button {:label "+ Ask agent" :short-label "+ Ask agent" :icon :ask-ai-outline-20
                  :icon-class (css :width "40px" :height "40px") :tooltip tooltip
                  :btn-props (merge {:id "new-ask-agent" :disabled? disabled?
                                     :class (css :cursor :pointer :background-color (v :bg-ask-agent))
                                     :on-click #(flow/dispatch :ai.chat.state/ask-agent {:parent-id parent-id :from :folder-banner})}
                                    btn-props)}])

(defn- spacer
  "Original: Zni."
  []
  [:div {:class (css :flex-grow 1 :flex-basis "20px" :max-width "20px" :min-width "10px")}])

(def ^:private tooltips
  {:board [:<> "Diagrams, wireframes, " [:br] "and other visual thinking"]
   :page [:<> "Text editing with " [:br] "tables and embeds"]
   :folder [:<> "Group files in " [:br] "one place"]
   :tabbed-folder [:<> "Tabs for clustering " [:br] "files together"]})

(defn- buttons
  "Original: hoi."
  [{:keys [parent-id disabled? btn-props]}]
  (let [tip #(when-not disabled? (tooltips %))]
    [:div {:class (cx (css :position :relative :flex-grow 1 :padding "24px" :display :flex)
                      (when disabled? (css :pointer-events :none)))}
     [new-file-button {:parent-id parent-id :disabled? disabled? :file-type :board :tooltip (tip :board)
                       :btn-props btn-props}]
     [spacer]
     [new-file-button {:parent-id parent-id :disabled? disabled? :tooltip (tip :page) :file-type :page
                       :btn-props btn-props}]
     [spacer]
     ;; New from template (Wni) needs the template service, not in the local app.
     [spacer]
     (when (<sub :ai.chat.state/ask-agent-available?)
       [:<>
        [ask-agent-button {:parent-id parent-id :disabled? disabled? :btn-props btn-props
                           :tooltip (when-not disabled? "Visualize ideas quickly with AI")}]
        [spacer]])
     [new-folder-button {:label "+ New folder" :short-label "+ Folder" :icon :new-folder-40 :parent-id parent-id
                         :event :items.new.state.actions/new-folder
                         :disabled? disabled? :tooltip (tip :folder) :btn-props btn-props}]
     ;; The original leaves this out inside a tabbed folder
     ;; (:folder.state.tabbed-layout/tabbed-container?): pages are boards here.
     [:<>
      [spacer]
      [new-folder-button {:label "+ New tabbed folder" :short-label "+ Tabbed folder" :icon :new-tabbed-folder-40
                          :parent-id parent-id :disabled? disabled? :tooltip (tip :tabbed-folder)
                          :event :items.new.state.actions/new-tabbed-folder :btn-props btn-props}]]]))

(defn- create-row*
  "Original: ioi. The upgrade callouts for viewers (Gse/Ose/Mse,
  :workspace.state.role/show-upgrade-to-edit-folder-callout?) need
  workspace roles and plans, which the local app doesn't have."
  [parent-id]
  (let [pane-id (:pane-id (:pane (react/use-context pane-views/pane-context)))
        disabled? (flow/<sub :items.explorer.create.state/new-file-banner-disabled? parent-id pane-id)]
    [:div {:class (css :position :relative :z-index 1)}
     [:div {:class (css :overflow-x :auto :overflow-y :hidden :flex-shrink 0 :position :relative)}
      [:div [buttons {:parent-id parent-id :disabled? disabled?}]]
      (when disabled?
        [:div {:class (css :background-color (v :bg-canvas) :position :absolute :top 0 :left 0 :pointer-events :none
                           :width "100%" :height "100%" "us-4f9e728c us-4275dd15")
               :style {:opacity (if (flow/<sub :items.explorer.create.state/viewer? parent-id) 0.6 0.9)}}])]]))

(defn create-row
  [parent-id]
  [:f> create-row* parent-id])
