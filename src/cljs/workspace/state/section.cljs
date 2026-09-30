(ns workspace.state.section
  "Sections of a workspace sidebar (e.g. My boards)."
  (:require [uni.flow :as flow]
            [workspace.state.get]
            [workspace.state.user-item :as user-item]))

(declare expanded-path)

;; Sections start expanded, except the private section (My boards) and the
;; done/unstarted groups, which start collapsed until the user expands them.
(flow/reg-sub ::section-expanded?
              (fn [{:keys [active-workspace user-item]} section-key]
                (let [collapsed-by-default? (or (and (sequential? section-key) (= 2 (count section-key))
                                                     (contains? #{:done :unstarted} (last section-key)))
                                                (= section-key (:private-section-id active-workspace)))]
                  (get-in (:data user-item) (expanded-path section-key) (not collapsed-by-default?))))
              {:active-workspace [:workspace.state.get/active-workspace]
               :user-item [:workspace.state.user-item/active-workspace-user-item]})

(defn- expanded-path [section-path]
  (if (sequential? section-path) (conj (vec section-path) :expanded) [section-path :expanded]))

(defn set-section-expanded [db section-path expanded?]
  (user-item/assoc-in-active-workspace-user-item-data db (expanded-path section-path) expanded?))

(flow/reg-event ::set-section-expanded set-section-expanded)
