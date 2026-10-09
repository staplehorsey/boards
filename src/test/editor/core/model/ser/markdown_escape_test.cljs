(ns editor.core.model.ser.markdown-escape-test
  (:require [cljs.test :refer [deftest is]]
            [editor.core.model.ser.markdown :as md]
            [editor.core.model.ser.mrkdwn :as mrkdwn]))

(defn- p [text & [marks]] {:tag :p :leaves [{:text text :marks (or marks [])}]})
(defn- code [text] {:tag :code-block :syntax :auto :leaves [{:text text :marks []}]})
(defn- read-back [blocks] (mrkdwn/parse-blocks (md/blocks->markdown blocks) {:structure? true}))
(defn- text-of [b] (apply str (map :text (:leaves b))))

(deftest a-run-of-code-lines-is-one-fence
  (is (= "```\na\nb * c\n```" (md/blocks->markdown [(code "a") (code "b * c")])))
  (is (= ["a" "b * c"] (map text-of (read-back [(code "a") (code "b * c")])))))

(deftest signs-in-text-read-back-as-text
  (doseq [t ["2 * 3 * 4" "a_b_c" "[x](y)" "~~z~~" "# not a heading" "- not a bullet" "1. not a list" "a\\b" "`tick`"]]
    (let [[b] (read-back [(p t)])]
      (is (= t (text-of b)) t)
      (is (every? empty? (map :marks (:leaves b))) t)
      (is (= :p (:tag b)) t))))

(deftest a-divider-and-underline-survive
  (is (= :divider (:tag (first (read-back [{:tag :divider :leaves []}])))))
  (is (= [{:text "u" :marks [:u]}] (:leaves (first (read-back [(p "u" [:u])]))))))
