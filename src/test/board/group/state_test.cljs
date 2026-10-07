(ns board.group.state-test
  (:require [board.group.state :as group]
            [cljs.test :refer [deftest is]]))

(defn- note [id x y w h & [parent]]
  {:item-id id :parent-id :board :item-type :object
   :data (cond-> {:object-type :simple-note :rect {:x x :y y :width w :height h}}
           parent (assoc :parent-object-id parent))})

(def ^:private items
  (let [os [(note :big 0 0 2000 1500)
            (note :a 100 100 300 300)
            (note :b 2600 100 300 300)
            (note :c 150 150 40 40)
            (note :far 5000 5000 100 100)]]
    (into {} (map (juxt :item-id identity)) os)))

(deftest the-index-gives-the-parents-the-scan-does
  (let [index (group/candidate-index items)]
    (doseq [[id o] items]
      (is (= (group/calc-parent-id items o)
             (group/calc-parent-id items o :index index))
          (str id)))
    (is (some? (group/calc-parent-id items (items :c) :index index)) "it lies in a note")))

(deftest the-index-spans-cells
  (let [wide (note :wide 0 0 3000 100)
        inside (note :in 2100 10 50 50)
        items (into {} (map (juxt :item-id identity)) [wide inside])]
    (is (= :wide (group/calc-parent-id items inside :index (group/candidate-index items))))))

(defn- shape [id type x y w h order]
  {:item-id id :parent-id :board :item-type :object
   :data {:object-type type :rect {:x x :y y :width w :height h} :order [order]}})

(deftest an-overlay-hides-what-is-under-it-from-taking-children-but-frames
  (let [child (shape :child :text 120 120 20 20 9)
        note (shape :note :simple-note 0 0 400 400 1)
        overlay (shape :overlay :w-overlay 50 50 300 300 2)
        items (fn [& os] (into {} (map (juxt :item-id identity)) (conj os child)))]
    (is (= :note (group/calc-parent-id (items note) child)) "alone, the note takes it")
    (is (nil? (group/calc-parent-id (items note overlay) child)) "an overlay above the note hides it")
    (is (= :frame (group/calc-parent-id (items note overlay (shape :frame :frame 0 0 400 400 0)) child))
        "a frame under the overlay still takes it")
    (is (= :note (group/calc-parent-id (items note (shape :overlay :w-overlay 50 50 300 300 0)) child))
        "an overlay under the note leaves it")))

(defn- by-id [& os] (into {} (map (juxt :item-id identity)) os))

(deftest a-link-takes-children-only-without-a-snapshot
  (let [child (shape :child :text 120 120 20 20 9)
        link (shape :link :link 0 0 400 400 1)
        snap (assoc-in link [:data :snapshot] {:url "x"})]
    (is (= :link (group/calc-parent-id (by-id link child) child)))
    (is (nil? (group/calc-parent-id (by-id snap child) child)))))

(deftest a-stack-takes-tasks-and-notes-only
  (let [stack (shape :stack :stack 0 0 600 600 1)
        s (shape :s :shape 20 20 100 100 2)]
    (is (group/eligible-parent? stack (shape :n :note 20 20 100 100 2) {}))
    (is (group/eligible-parent? stack (shape :n :task 20 20 100 100 2) {}))
    (is (not (group/eligible-parent? stack s {})))
    (is (nil? (group/calc-parent-id (by-id stack s) s)))))

(deftest a-task-over-a-stack-goes-by-the-pointer
  (let [stack (shape :stack :stack 0 0 600 600 1)
        task (shape :t :task 20 20 100 100 2)
        items (by-id stack task)]
    (is (nil? (group/calc-parent-id items task)) "no pointer: it keeps its parent")
    (is (= :stack (group/calc-parent-id items task :pointer-pos {:x 30 :y 30})))
    (is (nil? (group/calc-parent-id items task :pointer-pos {:x 30 :y 30} :open-stack-id :stack))
        "the stack whose panel is open does not take it")))

(deftest a-note-keeps-its-parent
  (let [box (shape :box :shape 0 0 600 600 1)
        note (assoc-in (shape :n :note 20 20 100 100 2) [:data :parent-object-id] :elsewhere)]
    (is (= :elsewhere (group/calc-parent-id (by-id box note) note)))))

(deftest a-parent-is-not-taken-into-its-own-child
  (let [outer (shape :outer :shape 0 0 600 600 1)
        inner (assoc-in (shape :inner :shape 100 100 100 100 2) [:data :parent-object-id] :outer)
        items (by-id outer inner)]
    (is (not (group/eligible-parent? inner outer {:items items})) "outer is an ancestor of inner")
    (is (group/eligible-parent? outer inner {:items items}))))

(deftest a-child-of-the-parents-size-needs-a-frame
  (is (not (group/eligible-child? (shape :c :shape 0 0 100 100 1) (shape :p :shape 0 0 100 100 0))))
  (is (group/eligible-child? (shape :c :shape 0 0 100 100 1) (shape :p :frame 0 0 100 100 0)))
  (is (not (group/eligible-child? (shape :c :frame 0 0 100 100 1) (shape :p :shape 0 0 200 200 0))) "a frame goes in frames")
  (is (group/eligible-child? (shape :c :mindmap 0 0 100 100 1) (shape :p :frame 0 0 200 200 0)))
  (is (not (group/eligible-child? (shape :c :note 0 0 100 100 1) (shape :p :frame 0 0 200 200 0))) "a note goes in a stack"))

(deftest a-mindmap-moved-by-the-pointer-keeps-its-parent
  (let [m (assoc-in (shape :m :mindmap 20 20 100 100 2) [:data :parent-object-id] :root)
        frame (shape :f :frame 0 0 600 600 1)
        items (by-id frame m)]
    (is (= :root (group/calc-parent-id items m :pointer-pos {:x 1 :y 1} :direct-ids #{:m})))
    (is (= :f (group/calc-parent-id items m :direct-ids #{:m})))))
