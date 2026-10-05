(ns red.keyboard.views
  "Key bindings held by a mounted view."
  (:require [reagent.core :as r]
            [red.keyboard :as keyboard]))

(defn- bindings*
  "Mounted afresh on each render of `bindings` (it is keyed anew), so the
  handlers bound are always the current ones."
  [bindings]
  (let [context (keyword (gensym "kb"))]
    (r/create-class
     {:display-name "keyboard-bindings"
      :component-did-mount (fn [_]
                             (doseq [[keystring handler] bindings]
                               (when handler (keyboard/bind! context keystring (fn [_ _] (handler))))))
      :component-will-unmount (fn [_] (keyboard/unbind! context))
      :reagent-render (fn [_] nil)})))

(defn bindings
  "Binds {keystring handler} while mounted. Handlers take no arguments; a
  truthy result consumes the key. Renders nothing. Original: IW (hWm)."
  [bindings]
  ^{:key (str (gensym "kb"))} [bindings* bindings])
