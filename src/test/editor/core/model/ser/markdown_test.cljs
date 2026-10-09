(ns editor.core.model.ser.markdown-test
  (:require [cljs.test :refer [deftest is]]
            [editor.core.model.ser.markdown :as md]
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [editor.core.model.nodes :as nodes]))

(defn- b [tag text & {:as more}] (merge {:tag tag :indent 0 :leaves (if (seq text) [{:text text :marks []}] [])} more))

(deftest marks-wrap-the-text-they-cover
  (is (= "Hello **bold** and *it* and `code` and ~~gone~~ x"
         (md/leaves->markdown (mrkdwn/inline-leaves "Hello **bold** and *it* and `code` and ~~gone~~ x" []))))
  (is (= "a **b *c* d** e" (md/leaves->markdown [{:text "a " :marks []} {:text "b " :marks [:b]} {:text "c" :marks [:b :i]}
                                                {:text " d" :marks [:b]} {:text " e" :marks []}])))
  (is (= "see [docs](https://d.com) end"
         (md/leaves->markdown (mrkdwn/inline-leaves "see [docs](https://d.com) end" [])))))

(deftest blocks-are-lines-with-their-markers
  (is (= (str "# Title\n## Mid\n- one\n    - nested\n1. first\n2. second\n- [ ] todo\n- [x] done\n> quoted\nplain\n---")
         (md/blocks->markdown [(b :h1 "Title") (b :h2 "Mid") (b :ul "one") (b :ul "nested" :indent 1)
                               (b :ol "first") (b :ol "second") (b :checklist "todo") (b :checklist "done" :checked? true)
                               (b :p "quoted" :quote-level 1) (b :p "plain") (b :divider "")]))))

(deftest numbering-starts-again-after-another-kind-of-block
  (is (= "1. a\n2. b\nbreak\n1. c"
         (md/blocks->markdown [(b :ol "a") (b :ol "b") (b :p "break") (b :ol "c")]))))

(deftest code-blocks-are-fenced
  (is (= "```js\nlet x\n```" (md/blocks->markdown [(b :code-block "let x" :syntax :js)])))
  (is (= "```\nlet x\n```" (md/blocks->markdown [(b :code-block "let x" :syntax :auto)]))))

(deftest what-is-written-reads-back
  (let [blocks [(b :ul "one") (b :ul "nested" :indent 1) (b :ol "first") (b :checklist "done" :checked? true)]
        read (mrkdwn/parse-blocks (md/blocks->markdown blocks))]
    (is (= [[:ul 0 "one"] [:ul 1 "nested"] [:ol 0 "first"] [:checklist 0 "done"]]
           (map (fn [{:keys [tag indent leaves]}] [tag indent (nodes/text (nodes/build leaves))]) read)))))
