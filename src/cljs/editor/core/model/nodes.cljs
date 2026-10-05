(ns editor.core.model.nodes
  "The inline content of a text block: strings and mark elements nested in
  each other (`[\"Plain \" [:b \"bold\" [:i \"both\"]] [:i \"it\"]]`), with
  [:soft-return] for a line break inside the block. Edits work on the
  block's leaves (each run of text with the marks around it, outermost
  first) and build the tree again: consecutive leaves under the same mark
  share its element, so the tree keeps the shape the marks were added in.
  Original: editor.core.model.nodes, which keeps the content as a token
  list of open and close marks; this reproduces the trees it saves.")

(defn element? [node] (and (vector? node) (keyword? (first node))))

(defn mark-key
  "The mark of an element head: [:a {:href …}] is an :a."
  [head]
  (if (vector? head) (first head) head))

(defn- head
  "What tells an element apart from its siblings: its tag, and its
  attributes when it has any."
  [el]
  (if (map? (second el)) [(first el) (second el)] (first el)))

(defn- children [el] (if (map? (second el)) (drop 2 el) (rest el)))

(defn- head->element [h] (if (vector? h) h [h]))

(defn leaves
  "The runs of `content`: [{:text :marks}], marks outermost first. A soft
  return is a run of \"\\n\" inside its own :soft-return mark."
  [content]
  (letfn [(walk [node marks]
            (cond (string? node) (when (seq node) [{:text node :marks marks}])
                  (= :soft-return (first node)) [{:text "\n" :marks (conj marks :soft-return)}]
                  (element? node) (mapcat #(walk % (conj marks (head node))) (children node))
                  :else nil))]
    (vec (mapcat #(walk % []) content))))

(defn leaves-with-ids
  "`leaves`, each with the :ids of its marks: elements are numbered in
  document order from 1 within the block. Original: the mark ids of the
  text engine (the [:g {:id \"<idx>-<n>\"}] groups of a run)."
  [content]
  (let [n (volatile! 0)]
    (letfn [(walk [node marks ids]
              (cond (string? node) (when (seq node) [{:text node :marks marks :ids ids}])
                    (= :soft-return (first node))
                    [{:text "\n" :marks (conj marks :soft-return) :ids (conj ids (vswap! n inc))}]
                    (element? node) (let [id (vswap! n inc)]
                                      (vec (mapcat #(walk % (conj marks (head node)) (conj ids id)) (children node))))
                    :else nil))]
      (vec (mapcat #(walk % [] []) content)))))

(defn- conj-text [out s]
  (cond (empty? s) out
        (string? (peek out)) (conj (pop out) (str (peek out) s))
        :else (conj out s)))

(defn build
  "The content tree of `leaves`."
  [leaves]
  (loop [out [] ls (seq leaves)]
    (if-let [{:keys [text marks]} (first ls)]
      (let [m (first marks)]
        (cond
          (nil? m) (recur (conj-text out text) (next ls))
          (and (= :soft-return m) (= 1 (count marks))) (recur (conj out [:soft-return]) (next ls))
          :else (let [[group more] (split-with #(= m (first (:marks %))) ls)]
                  (recur (conj out (into (head->element m) (build (map #(update % :marks subvec 1) group))))
                         more))))
      out)))

(defn text
  "The plain text of `content` (a soft return is a \"\\n\")."
  [content]
  (apply str (map :text (leaves content))))

(defn split-leaves
  "`leaves` split at text offset `offset`: [before after]."
  [leaves offset]
  (loop [before [] ls (seq leaves) n offset]
    (if-let [l (first ls)]
      (let [len (count (:text l))]
        (cond (<= n 0) [before (vec ls)]
              (<= len n) (recur (conj before l) (next ls) (- n len))
              :else [(conj before (assoc l :text (subs (:text l) 0 n)))
                     (into [(assoc l :text (subs (:text l) n))] (next ls))]))
      [before []])))

(defn- plain-marks
  "Marks without the soft return's own."
  [marks]
  (filterv #(not= :soft-return %) marks))

(defn marks-at
  "The marks text typed at `offset` takes: those of the run before it (or,
  at the start, after it). A link doesn't go on past its end."
  [content offset]
  (let [ls (leaves content)
        [before after] (split-leaves ls offset)
        after-marks (set (:marks (first after)))]
    (if-let [b (peek before)]
      (filterv #(or (not= :a (mark-key %)) (after-marks %)) (plain-marks (:marks b)))
      (plain-marks (:marks (first after))))))

(defn insert-text
  "`content` with `s` inserted at `offset`, marked `marks` (outermost
  first)."
  [content offset s marks]
  (let [[before after] (split-leaves (leaves content) offset)
        inserted (if (= "\n" s)
                   [{:text "\n" :marks (conj (vec marks) :soft-return)}]
                   [{:text s :marks (vec marks)}])]
    (build (concat before (when (seq s) inserted) after))))

(defn delete-range
  "`content` without the text from `from` to `to`."
  [content from to]
  (let [ls (leaves content)
        [before _] (split-leaves ls from)
        [_ after] (split-leaves ls to)]
    (build (concat before after))))

(defn slice
  "The leaves of `content` from `from` to `to` (nil: the end)."
  [content from to]
  (let [ls (leaves content)
        [_ after] (split-leaves ls from)]
    (if to (first (split-leaves after (- to from))) after)))

(defn has-mark? [leaf mark] (some #(= mark (mark-key %)) (:marks leaf)))

(defn wrapped?
  "Whether every run of text from `from` to `to` has `mark`. Original: vGa."
  [content from to mark]
  (let [ls (remove #(= "\n" (:text %)) (slice content from to))]
    (and (seq ls) (every? #(has-mark? % mark) ls))))

(defn- common-prefix [a b]
  (count (take-while true? (map = a b))))

(defn- add-mark
  "`leaf` marked `mark`. The mark opens where the selection starts: inside
  the elements that are open there already (those the run `before` the
  selection shares with this one), outside those that start with the
  selection."
  [leaf mark before]
  (if (has-mark? leaf mark)
    leaf
    (update leaf :marks (fn [ms] (let [n (common-prefix (plain-marks (:marks before)) ms)]
                                   (vec (concat (take n ms) [mark] (drop n ms))))))))

(defn- remove-mark [leaf mark]
  (update leaf :marks (fn [ms] (filterv #(not= mark (mark-key %)) ms))))

(defn set-mark
  "`content` with the text from `from` to `to` (nil: the end) marked
  `mark`, or unmarked when `on?` is false."
  [content from to mark on?]
  (let [ls (leaves content)
        [before rest-ls] (split-leaves ls from)
        [middle after] (if to (split-leaves rest-ls (- to from)) [rest-ls []])
        f (if on? #(add-mark % mark (peek before)) #(remove-mark % mark))]
    (build (concat before (map f middle) after))))
