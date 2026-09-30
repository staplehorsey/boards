(ns workspace.state.section
  "Sections of a workspace sidebar (e.g. My boards)."
  (:require [uni.flow :as flow]
            [workspace.state.user-item :as user-item]))

(defn- expanded-path [section-path]
  (if (sequential? section-path) (conj (vec section-path) :expanded) [section-path :expanded]))

(defn set-section-expanded [db section-path expanded?]
  (user-item/assoc-in-active-workspace-user-item-data db (expanded-path section-path) expanded?))

(flow/reg-event ::set-section-expanded set-section-expanded)
