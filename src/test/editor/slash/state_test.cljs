(ns editor.slash.state-test
  (:require [cljs.test :refer [deftest is]]
            [editor.slash.state :as slash]))

(deftest the-menu-is-in-groups
  (is (= [:p :h1 :h2 :h3 :ul :ol :checklist :code-block :callout :quote :table :togglelist
          :board :doc :folder :embed :image :video :file :template :section-divider :line-divider :workspace-link :external-link :emoji]
         (mapv first slash/menu-items)))
  (is (= [0 0 0 0 1 1 1 2 2 2 2 2 3 3 3 3 3 3 3 3 4 4 5 5 5] (mapv #(nth % 4) slash/menu-items))))

(deftest table-is-in-the-menu
  (is (= [:table] (mapv first (slash/matches "tab")))))

(deftest typing-narrows-the-menu
  (is (= [:h1 :h2 :h3] (mapv first (slash/matches "head"))))
  (is (= [:workspace-link :external-link] (mapv first (slash/matches "link"))))
  (is (= [:image] (mapv first (slash/matches "imag")))))
