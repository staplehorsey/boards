(ns team.views.home-intro
  "\"Give your team a home\": on the page of a team without a home tab, for
  whoever manages the team, two cards make one (a doc or a board named \"<Team>
  Home\", set as the team's home and opened), and \"Hide the home tab\" puts
  the offer away (it says where to find it again). Original: QPi with NPi
  and KPi (main.js:365440-365640). The original starts the home from a
  template of its template service (doc-template-id, board-template-id); a
  server of its own has none, so the home starts empty."
  (:require [app.api :as api]
            [app.snackbar.state]
            [file.model :as file]
            [file.state.create]
            [items.state :as items]
            [team.state.workspace-teams]
            [uni.flow :as flow :refer [<sub]]
            [workspace.settings.state :as settings]))

(defn- set-home!
  "Makes `item-id` the team's home once the server has it (it was just made)."
  [team-id item-id tries]
  (-> (api/call! "team.update" {:team-id team-id :home-item-id (str item-id)})
      (.then (fn [_] (settings/load-teams!)))
      (.catch (fn [_] (when (pos? tries) (js/setTimeout #(set-home! team-id item-id (dec tries)) 400))))))

(flow/reg-event ::make-home
                ;; Original: NPi's click (N5d with the template and "<Team> Home").
                (fn [db {:keys [team-id section-id name]} file-type]
                  (if-let [section (items/get-item db section-id)]
                    (let [item (file/new-file section file-type {:title (str name " Home")})]
                      (set-home! team-id (:item-id item) 10)
                      (file.state.create/create-file db item {:from :team-home}))
                    db)))

(defn- hide! [team-id]
  (-> (api/call! "team.update" {:team-id team-id :hide-home-tab-intro? true})
      (.then (fn [_]
               (settings/load-teams!)
               ;; Original: KPi.
               (flow/dispatch :app.snackbar.state/show-snackbar
                              {:title "If you want to add a Team Home later, you can right-click any file."
                               :duration 5000})))
      (.catch (fn [_] nil))))

(defn- card
  "Original: NPi."
  [{:keys [title image width height on-click data-wc]}]
  [:button {:type :button :data-wc data-wc :on-click on-click
            :style {:display :flex :flex-direction :column :align-items :center :gap "12px" :padding "16px"
                    :border "1px solid var(--us-border-base-1a2a8605)" :border-radius "10px" :cursor :pointer
                    :background "var(--us-bg-base-4315fdef)" :color "var(--us-fg-base-3a2db074)" :font "inherit"
                    :width "300px"}}
   [:div {:style {:height "190px" :display :flex :align-items :center :justify-content :center}}
    [:img {:src image :width width :height height :alt ""}]]
   [:span {:style {:font-weight 600}} title]])

(defn intro
  "Shown on a team's page while the team has no home, to whoever manages it."
  [team]
  (when (and team (:admin? team) (nil? (:home-item-id team)) (not (:hide-home-tab-intro? team)))
    [:div {:data-wc "team-home-intro"
           :style {:display :flex :flex-direction :column :align-items :center :gap "12px" :padding "32px 24px 8px"
                   :font-family "Dinsical,system-ui,sans-serif" :color "var(--us-fg-base-3a2db074)"}}
     [:h2 {:style {:margin 0 :font-size "22px" :font-weight 700}} "Give your team a home"]
     [:p {:style {:margin 0 :color "var(--us-fg-subtle-ec02c4a4)"}} "This is a great place to highlight important team information."]
     [:div {:style {:display :flex :gap "16px" :flex-wrap :wrap :justify-content :center :margin-top "8px"}}
      [card {:title "Start with a doc template" :data-wc "team-home-doc"
             :image "/s/images/team-home-doc-thumbnail_e57a2ff01c1bfebbdf2419ff0c33c20b.png" :width 230 :height 184
             :on-click #(flow/dispatch ::make-home team :page)}]
      [card {:title "Start with a board template" :data-wc "team-home-board"
             :image "/s/images/team-home-board-thumbnail_8dfd5e25425209b48d55c2b0cf0e1907.png" :width 279 :height 158
             :on-click #(flow/dispatch ::make-home team :board)}]]
     [:button {:type :button :data-wc "team-home-hide" :on-click #(hide! (:team-id team))
               :style {:border :none :background :transparent :color "var(--us-fg-subtle-ec02c4a4)" :cursor :pointer
                       :font "inherit" :text-decoration :underline :padding "4px"}}
      "Hide the home tab"]]))
