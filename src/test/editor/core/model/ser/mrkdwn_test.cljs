(ns editor.core.model.ser.mrkdwn-test
  (:require [cljs.test :refer [deftest is]]
            [editor.core.model.nodes :as nodes]
            [editor.core.model.ser.mrkdwn :as mrkdwn]))

(defn- content [leaves] (nodes/build leaves))

(deftest inline-markdown-matches-the-reference
  ;; The reference pastes this as these marks.
  (is (= ["Hello " [:b "bold"] " and " [:i "it"] " and " [:code "code"] " and " [:s "gone"] " x"]
         (content (mrkdwn/inline-leaves "Hello **bold** and *it* and `code` and ~~gone~~ x" []))))
  (is (= ["see " [:a {:href "https://d.com"} "docs"] " end"]
         (content (mrkdwn/inline-leaves "see [docs](https://d.com) end" [])))))

(deftest block-markdown-matches-the-reference
  (is (= [[:ul 0 nil ["one"]] [:ul 0 nil ["nested"]] [:ol 0 nil ["first"]] [:checklist 0 false ["todo"]]
          [:checklist 0 true ["done"]] [:p 0 nil ["Title"]] [:p 0 nil ["quote"]] [:p 0 nil ["plain"]]]
         (map (fn [{:keys [tag indent checked? leaves]}] [tag indent checked? (content leaves)])
              (mrkdwn/parse-blocks "- one\n  - nested\n1. first\n- [ ] todo\n- [x] done\n# Title\n> quote\nplain")))))

(deftest copied-text-reads-as-markdown-when-it-has-enough-of-it
  ;; Such text is pasted as markdown, not as the HTML it came with.
  (is (mrkdwn/markdown-text? "# Title\nbody"))
  (is (mrkdwn/markdown-text? "see [docs](https://d.com)"))
  (is (mrkdwn/markdown-text? "**bold** and *it*"))
  (is (not (mrkdwn/markdown-text? "**bold** only")))
  (is (not (mrkdwn/markdown-text? "plain words, nothing else"))))
