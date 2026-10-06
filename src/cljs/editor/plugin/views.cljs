(ns editor.plugin.views
  "What editor plugins add to the editor's view. Original: editor.plugin.views
  (plugin-css, selection-contextbar-content*; main.js:452253-452270)."
  (:require [editor.plugin.hooks :as hooks]))

(defmulti plugin-css
  "The CSS rules a plugin adds to the editor (hiccup rules), or nil."
  (fn [plugin] (:id plugin)))

(defmethod plugin-css :default [_] nil)

(defmulti selection-contextbar-content*
  "What a plugin puts in the context bar over a selection, or nil."
  (fn [plugin & _] (:id plugin)))

(defmethod selection-contextbar-content* :default [_ & _] nil)

(defmulti block-css
  "The style a plugin gives a block of the editor's object, as a map of CSS
  properties, or nil. Original: block-css (Ftd, main.js:452298), merged over
  the block's own style by Gtd."
  (fn [plugin & _] (:id plugin)))

(defmethod block-css :default [_ & _] nil)

(defn block-css-of
  "The styles the plugins of editor `editor-id` give block `id` of `object`."
  [editor-id object id block]
  (not-empty (apply merge (keep #(block-css % object id block) (hooks/plugins editor-id)))))

(defn css-of
  "The CSS rules of the plugins of editor `editor-id`."
  [editor-id]
  (keep plugin-css (hooks/plugins editor-id)))

(defn- decls [m]
  (apply str (for [[k v] m] (str (name k) ":" v ";"))))

(defn rules->css
  "CSS text for plugin rules `[selector decls-or-nested-rules ...]` under
  class `scope`; a selector starting with & is the scope itself."
  [scope rules]
  (letfn [(render [prefix [sel & more]]
            (let [sel' (if (clojure.string/starts-with? sel "&") (str prefix (subs sel 1)) (str prefix " " sel))]
              (apply str
                     (for [x more]
                       (if (map? x) (str sel' "{" (decls x) "}") (render sel' x))))))]
    (apply str (map #(render (str "." scope) %) rules))))
