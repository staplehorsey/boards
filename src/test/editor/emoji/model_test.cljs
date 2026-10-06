(ns editor.emoji.model-test
  (:require [cljs.test :refer [deftest is]]
            [common.reactions.state.emoji :as emoji-state]
            [editor.core.views.input :as input]
            [editor.emoji.model :as plugin]
            [editor.plugin.hooks :as hooks]))

(def id #uuid "00000000-0000-4000-8000-0000000000cc")
(def vk {:draft-id id})

(defn- typed-colon
  "A draft with `text` whose caret is at its end, as after typing the last colon."
  [text]
  (let [db (-> {} (input/make-draft id text)
               (emoji-state/set-emojis {:emojis {"smile" {:skins [{:native "😄"}]}} :aliases {"happy" "smile"}}))
        [[bid _]] (input/sorted-blocks (input/object db vk id))]
    [(assoc db ::input/caret [bid (count text)]) bid]))

(deftest a-closed-shortcode-becomes-its-emoji
  (let [[db bid] (typed-colon "hi :smile:")
        db (hooks/on-insert-nodes-at-focus-hook db plugin/plugin id vk ":")]
    (is (= "hi 😄" (input/draft-text db id)))
    (is (= [bid 5] (input/caret db)))))

(deftest aliases-count
  (let [[db _] (typed-colon ":happy:")
        db (hooks/on-insert-nodes-at-focus-hook db plugin/plugin id vk ":")]
    (is (= "😄" (input/draft-text db id)))))

(deftest unknown-names-and-other-keys-leave-the-text
  (let [[db _] (typed-colon "a :nope:")]
    (is (= "a :nope:" (input/draft-text (hooks/on-insert-nodes-at-focus-hook db plugin/plugin id vk ":") id))))
  (let [[db _] (typed-colon "a :smile:")]
    (is (= "a :smile:" (input/draft-text (hooks/on-insert-nodes-at-focus-hook db plugin/plugin id vk "x") id)))))
