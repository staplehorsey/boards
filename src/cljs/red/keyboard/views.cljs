(ns red.keyboard.views
  "Key bindings held by a mounted view."
  (:require [reagent.core :as r]
            [red.keyboard :as keyboard]))

(defn- bindings*
  "Mounted afresh on each render of `bindings` (it is keyed anew), so the
  handlers bound are always the current ones."
  [bindings & {:keys [modal?]}]
  (let [context (keyword (gensym "kb"))]
    (r/create-class
     {:display-name "keyboard-bindings"
      :component-did-mount (fn [_]
                             (when modal? (keyboard/push-modal!))
                             (doseq [[keystring handler] bindings]
                               (when handler (keyboard/bind! context keystring (fn [_ _] (handler))))))
      :component-will-unmount (fn [_]
                                (keyboard/unbind! context)
                                (when modal? (keyboard/pop-modal!)))
      :reagent-render (fn [_] nil)})))

(defn bindings
  "Binds {keystring handler} while mounted. Handlers take no arguments; a
  truthy result consumes the key. With :modal? true only these, and bindings
  made after them, apply while mounted. Renders nothing. Original: IW (hWm)."
  [bindings & {:keys [modal?]}]
  ^{:key (str (gensym "kb"))} [bindings* bindings :modal? modal?])
