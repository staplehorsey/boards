(ns board.clipboard.apps.objects
  "The objects the converters of other apps' clipboards make that need what the editor adds to the board
  (apart from board.clipboard.apps.build, which is made of what needs none of it)."
  (:require [board.movable.state.add :as movable-add]
            [clojure.string :as str]
            [uni.core.str-index :as str-index]))

(defn code-object
  "A code object of board `file-id` for the lines of `text`, in `syntax`, with line numbers. Original: tEf
  (R0d with :code, v1f)."
  [db file-id text syntax]
  (-> (movable-add/new-unstyled-object db {:type :code} file-id)
      (assoc-in [:data :content]
                (second (reduce (fn [[prev out] line]
                                  (let [k (str-index/key-between prev nil)]
                                    [k (assoc out (random-uuid) {:tag :code-block :idx k :syntax syntax :content (if (seq line) [line] [])})]))
                                [nil {}] (str/split text #"\n" -1))))
      (assoc-in [:data :line-numbers?] true)))
