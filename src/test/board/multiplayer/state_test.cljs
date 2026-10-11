(ns board.multiplayer.state-test
  (:require [board.multiplayer.state :as mp]
            [uni.flow :as flow]
            [cljs.test :refer [deftest is testing]]))

(def ^:private a "3a794210-7557-47ad-90ea-74531edd5ec3")
(def ^:private b "a8d8e84f-a5cd-4760-8dce-e9210b575115")

(deftest presence-of-a-pointer-and-selection
  (let [user (mp/presence-user (uuid "1a000000-0000-4000-8000-000000000001")
                               {:name "Ada" :pos {:x 1 :y 2} :selection [a b]})]
    (is (= {:x 1 :y 2} (:pos user)))
    (testing "object ids become uuids, as the items are keyed"
      (is (= #{(uuid a) (uuid b)} (:selection user))))
    (is (not-any? #(contains? user %) [:input-object :moving :selection-rect]))))

(deftest presence-without-a-position
  (is (nil? (:pos (mp/presence-user (uuid "1a000000-0000-4000-8000-000000000001") {:pos {:x nil :y 2}})))))

(deftest presence-of-edits-moves-and-selection-rects
  (let [user (mp/presence-user (uuid "5b000000-0000-4000-8000-000000000002")
                               {:input-object a
                                :moving {:ids [b] :origin {:x 10 :y 20} :delta {:x -5 :y 6}}
                                :selection-rect {:origin {:x 3 :y 4}}})]
    (is (= (uuid a) (:input-object user)))
    (is (= {:ids [(uuid b)] :origin {:x 10 :y 20} :delta {:x -5 :y 6}} (:moving user)))
    (is (= {:origin {:x 3 :y 4}} (:selection-rect user)))))

(deftest a-move-without-ids-is-no-move
  (is (nil? (:moving (mp/presence-user (uuid "5b000000-0000-4000-8000-000000000002")
                                       {:moving {:ids [] :origin {:x 0 :y 0}}})))))

(deftest presence-is-kept-by-board-and-connection
  (let [board (uuid a)
        db (-> {}
               (mp/set-presence board "c1" (uuid "1a000000-0000-4000-8000-000000000001") {:name "Ada"})
               (mp/set-presence board "c2" (uuid "5b000000-0000-4000-8000-000000000002") {:name "Bob"})
               (mp/set-presence board "c1" (uuid "1a000000-0000-4000-8000-000000000001") {:name "Ada B"}))]
    (is (= #{"c1" "c2"} (set (keys (get-in db [::mp/mp board])))))
    (is (= "Ada B" (get-in db [::mp/mp board "c1" :name])))
    (is (= #{"c2"} (set (keys (get-in (mp/remove-connection db "c1") [::mp/mp board])))))))

(deftest local-presence-is-what-the-sender-reads
  ;; The sender shows the server this sub's value: it once took the file id
  ;; as the wrong argument and always read nil, so nobody saw our pointer.
  (let [board (uuid a)
        db (mp/notify-pointer-pos {} board (uuid b) {:x 1 :y 2})]
    (is (= {:x 1 :y 2} (:pos (flow/sub db ::mp/local-presence board))))
    (is (nil? (flow/sub db ::mp/local-presence (uuid b))))))

(deftest a-doc-presence-has-the-caret-and-the-selection
  (let [id "00000000-0000-4000-8000-0000000000b1"
        u (mp/presence-user "u1" {:name "Ada" :anchor [id 2] :focus [id 5]})]
    (is (= [(uuid id) 2] (:anchor u)))
    (is (= [(uuid id) 5] (:focus u))))
  (is (nil? (:focus (mp/presence-user "u1" {:name "Ada" :anchor ["" 1] :focus ["" 1]}))) "no block id")
  (is (nil? (:anchor (mp/presence-user "u1" {:name "Ada"})))))


(deftest a-doc-caret-can-be-the-character-it-follows
  (let [id (str (random-uuid))
        u (mp/presence-user "u1" {:name "Ada" :anchor [id 2] :focus [id 2] :anchor-key [id "12/a/"] :focus-key [id nil]})]
    (is (= [(uuid id) "12/a/"] (:anchor-key u)))
    (is (= [(uuid id) nil] (:focus-key u)))
    (is (nil? (:anchor-key (mp/presence-user "u1" {:name "Ada" :anchor [id 2] :focus [id 2] :anchor-key [id "12/a/"]}))) "both or none")))

(deftest someone-without-a-name-is-an-animal
  (let [id #uuid "3f2a6c1e-9b7d-4c1a-8e2f-0a1b2c3d4e5f"
        u (mp/presence-user id {:name nil})]
    (is (re-matches #"Anonymous [A-Z][a-z]+" (:name u)))
    (is (string? (:emoji u)))
    (is (= u (mp/presence-user id {:name ""})) "the same animal each time")
    (is (= "Ann" (:name (mp/presence-user id {:name "Ann"}))) "a name is kept")
    (is (nil? (:emoji (mp/presence-user id {:name "Ann"}))))))
