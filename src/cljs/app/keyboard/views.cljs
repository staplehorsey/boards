(ns app.keyboard.views
  "Keyboard shortcut bindings mounted by views.")

;; TODO(port): the original frame binds global shortcuts here (Qie →
;; IW, main.js:236791: command menu, AI chat, go to parent, save, escape…).
;; It renders no DOM.
(defn global-shortcuts [] nil)
