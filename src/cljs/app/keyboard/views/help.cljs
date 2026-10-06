(ns app.keyboard.views.help
  "The keyboard shortcuts modal: the shortcuts available in the current
  context, grouped by keyboard mode. Original: app.keyboard.views.help
  (kb-shortcuts-modal DX/EX, u8d, gOg; main.js:309630, 490148)."
  (:require [app.keyboard.state :as keyboard]
            [app.root.state :as root-state]
            [app.root.views :as root-views]
            [clojure.string :as str]
            [common.dialog :as dialog]
            [common.shortcut :as shortcut]
            [uni.flow :as flow]))

(def modal-id ::kb-shortcuts-modal)

;; The modal is behind the experimental :keyboard-shortcut-modal feature,
;; which is off unless turned on ("Enables an experimental help modal for
;; viewing active keyboard shortcuts"; WOb with NSk).
(flow/reg-sub ::enabled? (fn [db] (boolean (get-in db [::features :keyboard-shortcut-modal]))))
(flow/reg-event ::set-enabled (fn [db on?] (assoc-in db [::features :keyboard-shortcut-modal] (boolean on?))))
(defmethod keyboard/kb-pred :kb-pred/keyboard-shortcut-modal [_ _] (flow/<sub ::enabled?))

(defn- visible-shortcuts
  "The shortcuts of each active mode that hold now and have a title, by
  mode. Original: u8d."
  [db]
  (let [mode->context (flow/sub db ::keyboard/mode->context)]
    (into (sorted-map)
          (keep (fn [[mode context]]
                  (let [ss (->> (keyboard/shortcuts mode context)
                                (filter #(and (:title %) (string? (:shortcut %))
                                              (keyboard/holds? (:when %) context)))
                                (sort-by :title))]
                    (when (seq ss) [mode ss]))))
          mode->context)))

(defn- row [{:keys [title shortcut]}]
  [:div {:style {:display :flex :justify-content :space-between :align-items :center :margin-bottom "6px"}}
   [:span {:style {:font-size "14px"}} title]
   [shortcut/shortcut shortcut]])

(defn- mode-group [mode shortcuts]
  [:div {:style {:margin-bottom "16px"}}
   [:div {:style {:font-size "12px" :font-weight 600 :text-transform :uppercase :opacity 0.6 :margin-bottom "6px"}}
    (str/replace (name mode) "-" " ")]
   (into [:div] (map-indexed (fn [i s] ^{:key i} [row s])) shortcuts)])

(defn- modal []
  [dialog/dialog {:on-close #(flow/dispatch ::root-state/set-modal-view nil)
                  :aria-labelledby "kb-shortcuts-title"}
   [:div {:style {:position :relative :width "100%" :max-width "560px" :border-radius "8px" :background-color "white" :padding "24px" :max-height "70vh" :overflow-y :auto}}
    [:h2 {:id "kb-shortcuts-title" :style {:margin 0 :font-size "20px" :font-weight 600}} "Keyboard Shortcuts"]
    [:p {:style {:font-size "14px" :opacity 0.6 :margin-bottom "16px"}}
     "Available shortcuts for the current context"]
    (into [:div] (map (fn [[mode ss]] ^{:key (str mode)} [mode-group mode ss]))
          (flow/<sub ::shortcuts))
    [:p {:style {:font-size "14px" :opacity 0.6 :margin-top "16px" :padding-top "12px" :border-top "1px solid #ddd" :text-align :center}}
     "Press Shift + ? to toggle this help"]]])

(flow/reg-sub ::shortcuts (fn [db] (visible-shortcuts db)))

(defmethod root-views/modal-view* modal-id [_ _] [modal])

(defn toggle
  "Shift-/ opens the modal, or closes it when shown. Original: the shift-/
  handler's iC."
  [db]
  (root-state/set-modal-view db (when-not (= modal-id (flow/sub db ::root-state/modal-view-id)) modal-id)))

(flow/reg-event ::toggle toggle)
