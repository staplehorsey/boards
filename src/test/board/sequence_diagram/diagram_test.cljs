(ns board.sequence-diagram.diagram-test
  (:require [board.sequence-diagram.diagram :as d]
            [cljs.test :refer [deftest is testing]]))

(defn- names [object] (mapv (comp d/text-of :content) (d/participants object)))
(defn- ids [object] (mapv :identifier (d/participants object)))

(defn- diagram-of
  "A diagram with participants :a :b :c (in that order)."
  []
  (-> {:data {:diagram {:participants {} :events {}}}}
      (d/add-participant :a 0)
      (d/add-participant :b 1)
      (d/add-participant :c 2)))

(deftest a-new-diagram-has-one-participant
  (let [dia (d/new-diagram :x)]
    (is (= ["Participant 1"] (mapv (comp d/text-of :content) (d/participants {:data {:diagram dia}}))))
    (is (= :dark-purple (get-in dia [:participants :x :style :color])))
    (is (= {} (:events dia)))))

(deftest participants-are-named-and-colored-in-turn
  (let [o (diagram-of)]
    (is (= ["Participant 1" "Participant 2" "Participant 3"] (names o)))
    (is (= [:dark-purple :blue :green] (mapv (comp :color :style) (d/participants o))))
    (is (= :dark-purple (d/participant-color 5)) "the colors come round")))

(deftest participants-go-where-they-are-put
  (let [o (-> (diagram-of) (d/add-participant :n 1))]
    (is (= [:a :n :b :c] (ids o)) "between the first and second")
    (is (= [:a :n :b :c :m] (ids (d/add-participant o :m 4))) "at the end")
    (is (= [:z :a :n :b :c] (ids (d/add-participant o :z 0))) "at the start")
    (testing "moved among the others"
      (is (= [:n :a :b :c] (ids (d/move-participant o :a 1))))
      (is (= [:a :b :c :n] (ids (d/move-participant o :n 3)))))
    (testing "targets one step left and right"
      (is (= 0 (d/participant-target-index o :n :left)))
      (is (= 2 (d/participant-target-index o :n :right)))
      (is (nil? (d/participant-target-index o :a :left)))
      (is (nil? (d/participant-target-index o :c :right))))))

(deftest removing-a-participant-removes-its-events
  (let [o (-> (diagram-of)
              (d/add-event :e1 :a :b 0)
              (d/add-event :e2 :b :c 1)
              (d/add-event :e3 :a :c 2))
        o (d/remove-participant o :b)]
    (is (= [:a :c] (ids o)))
    (is (= [:e3] (mapv :identifier (d/events o))))))

(deftest the-participants-count-follows-the-drag
  (let [o (diagram-of)
        n (volatile! 0)
        id-fn #(keyword (str "new" (vswap! n inc)))]
    (is (= 5 (count (d/participants (d/set-participants-count o 5 id-fn)))))
    (is (= [:a] (ids (d/set-participants-count o 1 id-fn))) "the last ones go")
    (is (= (ids o) (ids (d/set-participants-count o 3 id-fn))))))

(deftest events-are-ordered
  (let [o (-> (diagram-of)
              (d/add-event :e1 :a :b 0)
              (d/add-event :e2 :b :c 1)
              (d/add-event :e3 :c :a 2))]
    (is (= [:e1 :e2 :e3] (mapv :identifier (d/events o))))
    (testing "an event added between"
      (is (= [:e1 :x :e2 :e3] (mapv :identifier (d/events (d/add-event o :x :a :c 1))))))
    (testing "moved"
      (is (= [:e2 :e1 :e3] (mapv :identifier (d/events (d/move-event o :e1 1)))))
      (is (= [:e3 :e1 :e2] (mapv :identifier (d/events (d/move-event o :e3 0))))))
    (testing "steps up and down"
      (is (nil? (d/event-target-index o :e1 :up)))
      (is (= 1 (d/event-target-index o :e1 :down)))
      (is (= 1 (d/event-target-index o :e3 :up)))
      (is (nil? (d/event-target-index o :e3 :down))))
    (testing "a new event has an arrow and no text"
      (is (= {:head :arrow} (:style (d/event o :e1))))
      (is (= "" (d/text-of (:content (d/event o :e1))))))
    (testing "removed"
      (is (= [:e1 :e3] (mapv :identifier (d/events (d/remove-event o :e2))))))))

(deftest events-flip-and-dash
  (let [o (-> (diagram-of) (d/add-event :e :a :c 0))]
    (testing "an event goes the other way"
      (let [f (d/flip-event o :e)]
        (is (= [:c :a] ((juxt :from :to) (d/event f :e))))
        (is (= [:a :c] ((juxt :from :to) (d/event (d/flip-event f :e) :e))))))
    (testing "a message to itself swaps its head and tail"
      (let [loop (-> o (d/add-event :l :b :b 1) (d/flip-event :l))]
        (is (= [:b :b] ((juxt :from :to) (d/event loop :l))))
        (is (= {:head :none :tail :arrow} (:style (d/event loop :l))))))
    (testing "dashed and back"
      (is (= :dashes (get-in (d/toggle-dashed o :e) [:data :diagram :events :e :style :deco])))
      (is (= :outline (get-in (d/toggle-dashed (d/toggle-dashed o :e) :e) [:data :diagram :events :e :style :deco]))))))

(deftest events-slide-and-shift
  (let [o (-> (diagram-of) (d/add-event :e :a :b 0))]
    (testing "what an event can do"
      (is (= {:can-move-up? false :can-move-down? false :can-slide-left? false :can-slide-right? true
              :can-shift-1st-left? false :can-shift-1st-right? true :can-shift-2nd-left? true :can-shift-2nd-right? true}
             (d/can-move o :e))))
    (testing "sliding moves both ends"
      (let [s (d/slide-event o :e :right)]
        (is (= [:b :c] ((juxt :from :to) (d/event s :e))))
        (is (nil? (d/slide-event s :e :right)) "not off the end")
        (is (nil? (d/slide-event o :e :left)))))
    (testing "an end moves a participant"
      (is (= [:to :c] (d/shifted-endpoint o :e :right :right)) "the right end, right")
      (is (= [:from :b] (d/shifted-endpoint o :e :left :right)) "the left end, right")
      (is (nil? (d/shifted-endpoint o :e :left :left)))
      (let [flipped (d/flip-event o :e)]
        (is (= [:to :b] (d/shifted-endpoint flipped :e :left :right)) "the left end is the one it goes to")))))

(deftest sub-objects-are-walked-through
  (let [o (-> (diagram-of) (d/add-event :e1 :a :b 0) (d/add-event :e2 :b :c 1))
        p (fn [id] {:sub-object-type :participant :identifier id})
        e (fn [id] {:sub-object-type :event :identifier id})]
    (is (= (p :a) (d/first-sub-object o)))
    (is (= (p :b) (d/next-sub-object o (p :a) :right)))
    (is (nil? (d/next-sub-object o (p :c) :right)))
    (is (nil? (d/next-sub-object o (p :a) :left)))
    (is (= (e :e1) (d/next-sub-object o (p :b) :down)) "down to the first event")
    (is (nil? (d/next-sub-object o (p :b) :up)))
    (is (= (e :e2) (d/next-sub-object o (e :e1) :down)))
    (is (= (e :e1) (d/next-sub-object o (e :e2) :up)))
    (is (= (p :a) (d/next-sub-object o (e :e1) :up)) "up from the first event to the first participant")
    (is (nil? (d/next-sub-object o (e :e2) :down)))
    (is (nil? (d/next-sub-object o (e :e1) :left)))))

(deftest copies
  (let [o (-> (diagram-of) (d/add-event :e :a :b 0) (d/duplicate-participant :b :b2) (d/duplicate-event :e :e2 :a :c))]
    (is (= [:a :b :b2 :c] (ids o)))
    (is (= (d/text-of (:content (d/participant o :b))) (d/text-of (:content (d/participant o :b2)))))
    (is (= [:e :e2] (mapv :identifier (d/events o))))
    (is (= [:a :c] ((juxt :from :to) (d/event o :e2))))))

(deftest plain-text
  (let [o (-> (diagram-of) (d/add-event :e :a :b 0 :content (d/block-content "hello")))]
    (is (= "Participant 1\nParticipant 2\nParticipant 3\nParticipant 1 -> Participant 2: hello" (d/plain-text o)))))

;; Original: M6e, K8e and rEh.
(deftest participants-have-a-type-which-is-an-icon
  (let [o (diagram-of)]
    (is (= :participant (d/participant-type o :a)) "a plain participant")
    (let [o (d/set-participant-type o :a :database)]
      (is (= :database (d/participant-type o :a)))
      (is (= :database (get-in o [:data :diagram :participants :a :type])))
      (is (= :participant (d/participant-type o :b)) "the others are left")
      (is (not (contains? (get-in (d/set-participant-type o :a :participant) [:data :diagram :participants :a]) :type))
          "a plain participant has no type")
      (is (= :queue (d/participant-type (d/set-participant-type o :a :queue) :a))))
    (is (= [:participant :actor :database :boundary :control :queue :collections] d/participant-types))
    (is (= (set (rest d/participant-types)) (set (keys d/type-icons))) "every type but the plain one has an icon")
    (is (= (set d/participant-types) (set (keys d/type-labels))))))
