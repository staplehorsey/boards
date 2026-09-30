(ns common.elevated
  "Marks a subtree as drawn on an elevated surface (menus, tooltips), where
  components pick the -elevated variants of theme tokens."
  (:require [red.react :as react]))

(defonce context (react/create-context (str (gensym "fancy-elevated")) false))

(defn elevated? [] (react/use-context context))

(defn elevated [_props & children]
  (into [react/provider {:context context :value true}] children))
