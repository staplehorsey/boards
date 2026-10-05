(ns file.views.content
  "File items (boards, pages, themes): content* by file type."
  (:require [common.loader :as loader]
            [file.model :as file]
            [items.state :as items]
            [items.views.content :as content]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defn surface
  "A column filling the content area on the canvas background. Original: skh."
  [& args]
  (let [[props children] (if (map? (first args)) [(first args) (rest args)] [{} args])]
    [:div (update props :class (fn [c] (cx (css :background-color (v :bg-canvas) :display :flex :flex-grow 1
                                                :flex-direction :column :position :relative)
                                           c)))
     (into [:<>] children)]))

(defmulti content*
  "A file's content, by file type."
  (fn [item & _] (file/file-type item)))

(defmethod content* :default [item & _]
  (js/console.error "Selected file has no file type:" (clj->js item))
  [content/error* :not-found])

(defmulti parent-content*
  (fn [{:keys [parent-id]} & _] (<sub ::items/item-f parent-id file/file-type)))

(defmethod parent-content* :default [_ & children] (into [:<>] children))

(defmethod content/parent-content* :file [props & children]
  (into [parent-content* props] children))

(defn loading
  "Original: aT."
  []
  [loader/covering {}])

(defn- importing? [item]
  (boolean (or (get-in item [:data :import-id]) (get-in item [:data :backend-import-job-id]))))

(defmethod content/content* :file [item opts]
  (let [ready? (and (some? (:stag item))
                    (<sub ::items/children-loaded? (:item-id item))
                    (not (importing? item)))]
    [:<> (if ready? [content* item opts] [surface [loading]])]))
