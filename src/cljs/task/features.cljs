(ns task.features
  (:require [template.state :as template]
            [uni.flow :as flow]
            [workspace.state.get :as get]))

(flow/reg-sub ::tasks-in-boards? (fn [{:keys [is-template?]}] (not is-template?))
              (fn [file-id] {:is-template? [::template/is-template? file-id]}))

(flow/reg-sub ::notes-in-boards? :notes-in-boards?
              {:notes-in-boards? [::get/feature? :notes-in-boards]})
