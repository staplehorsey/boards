(ns editor.core.views.input-undo-test
  (:require [cljs.test :refer [deftest is]]
            [editor.core.views.input :as input]))

(def id #uuid "00000000-0000-4000-8000-0000000000bb")
(def vk {:draft-id id})

(deftest a-board-change-while-editing-is-undone-with-the-editor
  ;; The editor's history gets an entry for the board's checkpoint
  ;; (board.undo.state/reg-checkpoint while a text editor is open), and undoing
  ;; past it runs the board's undo (:input-undo?) on its way to the text's.
  (let [calls (atom [])
        db (input/make-draft {} id "text")]
    (reset! input/board-undo-fn (fn [db redo?] (swap! calls conj redo?) db))
    (let [db (-> db (input/reg-board-checkpoint id))
          db (input/undo db vk id false)]
      (is (= [false] @calls))
      (is (= [{:board-undo? true}] (get-in db [::input/undo id :redo])))
      (let [db (input/undo db vk id true)]
        (is (= [false true] @calls))
        (is (= [{:board-undo? true}] (get-in db [::input/undo id :undo])))))
    (reset! input/board-undo-fn nil)))
