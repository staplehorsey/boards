(ns app.keyboard.views
  "Keyboard shortcut bindings mounted by views."
  (:require [app.keyboard.state :as state]
            [reagent.core :as r]
            [reagent.ratom :as ratom]
            [uni.flow :as flow]))

;; TODO(port): the original frame binds global shortcuts here (Qie →
;; IW, main.js:236791: command menu, AI chat, go to parent, save, escape…).
;; It renders no DOM.
(defn global-shortcuts [] nil)

(defn mode-bindings
  "Keeps the active keyboard modes' shortcuts bound, rebinding when the modes
  or anything their predicates read change. Renders nothing. Original: Jce."
  []
  (r/with-let [bound (atom nil)
               tracker (binding [ratom/*ratom-context* nil]
                         (r/track! (fn []
                                     ;; Predicates read subscriptions reactively, so a
                                     ;; change in what they read rebinds too.
                                     (let [modes (flow/<sub ::state/mode->context)]
                                       (state/unbind-shortcuts! @bound)
                                       (state/bind-shortcuts! modes)
                                       (reset! bound (keys modes))))))]
    @tracker
    nil
    (finally
      (r/dispose! tracker)
      (state/unbind-shortcuts! @bound))))
