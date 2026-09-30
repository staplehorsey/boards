(ns app.context-menu.state
  (:require [uni.flow :as flow]))

(flow/reg-sub ::root (fn [db] (get db ::root)))
(flow/reg-sub ::menu :context-menu [::root])
(flow/reg-sub ::menu-open?
              (fn [menu & {:keys [menu-id uuid]}]
                (boolean (and menu (or (nil? menu-id) (= menu-id (:menu menu))) (or (nil? uuid) (= uuid (:uuid menu))))))
              [::menu])
