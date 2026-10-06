(ns editor.core.model.frame
  "A frame's name as the editor sees it: one paragraph (frames keep their
  name in :text and have no blocks). Original: the frame label's editor.")

(def block-id
  "The id of the one paragraph a frame's name is edited in."
  #uuid "f4a3e1b2-7c5d-4e6f-8a9b-0c1d2e3f4a5b")

(defn frame? [o] (= :frame (get-in o [:data :object-type])))

(defn editable
  "`o` as the editor sees it: a frame's name (its :text) is one paragraph,
  which isn't stored."
  [o]
  (if (frame? o)
    (assoc-in o [:data :content] {block-id {:tag :p :idx "1" :content (if-let [t (not-empty (get-in o [:data :text]))] [t] [])}})
    o))
