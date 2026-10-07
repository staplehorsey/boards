(ns app.keyboard.views
  "Keyboard shortcut bindings mounted by views."
  (:require [ai.chat.state]
            [app.context-menu.state]
            [app.keyboard.state :as state]
            [app.root.state]
            [command.state]
            [debug.sidebar.state]
            [items.new.state]
            [reagent.core :as r]
            [reagent.ratom :as ratom]
            [red.keyboard.views :as kb]
            [uni.flow :as flow]
            [workspace.state.get]))

(defn- consume! [event & args] (apply flow/dispatch event args) true)

(defn- new-item!
  "Original: Lie."
  []
  (when (flow/<sub :workspace.state.get/editor?)
    (consume! :items.new.state/show-new-item-modal {:context :keyboard-shortcut})))

(defn global-shortcuts
  "The app-wide shortcuts every frame binds. Renders no DOM. Original: Qie.
  defmod-shift-f12 (the debug sidebar) and defmod-shift-y only act with the debug feature, which
  the local app lacks unless the person is a platform admin or sets it in the local config.
  defmod-, opens the Preferences page, which the reference build shows nothing for locally.
  defmod-. opens or closes the AI chat (the command Agent), where the server has one;
  elsewhere it does nothing, as in the reference build locally."
  []
  [kb/bindings
   {"defmod-alt-`" new-item!
    "defmod-alt-n" new-item!
    "defmod-k" #(consume! :command.state/open-cmd-menu)
    ;; Original: the Agent command's keybinding (n$m, "defmod-.").
    "defmod-." #(when (flow/<sub :ai.chat.state/available?) (consume! :ai.chat.state/toggle-open))
    ;; The debug sidebar, for staff and developers.
    "defmod-shift-f12" #(when (flow/<sub :debug.sidebar.state/debug?) (consume! :debug.sidebar.state/toggle-sidebar))
    ;; The browser's save page, except in Arc (whose command bar takes it).
    "defmod-s" (fn [] true)
    "defmod-esc" #(consume! :app.root.state/dispatch-go-to-parent)
    "esc" #(when (flow/<sub :app.context-menu.state/menu-open?) (consume! :app.context-menu.state/hide-menu))
    "alt-esc" #(consume! :app.root.state/dispatch-go-to-parent)}])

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
                                       ;; A mode's :rebind-sub (e.g. whether the user can write the
                                       ;; board) and the plan's object limit rebind too.
                                       (doseq [[_ {:keys [rebind-sub]}] modes :when rebind-sub]
                                         (apply flow/<sub rebind-sub))
                                       (flow/<sub :workspace.state.get/object-limit-reached?)
                                       (state/unbind-shortcuts! @bound)
                                       (state/bind-shortcuts! modes)
                                       (reset! bound (keys modes))))))]
    @tracker
    nil
    (finally
      (r/dispose! tracker)
      (state/unbind-shortcuts! @bound))))
