(ns file.state.viewers
  "Who is viewing a file, from the presence of the others on its board
  (board.multiplayer.state). Original: elc (the viewers of a file) and Udi
  (who is online, in words), main.js:207492, 347980."
  (:require [clojure.string :as str]))

(defn initials
  "The initials of `name`: the first letters of its first two words."
  [name]
  (let [words (remove str/blank? (str/split (or name "") #"[\s@.]+"))]
    (str/upper-case (apply str (map first (take 2 words))))))

(defn viewers-in
  "The people viewing, one per person, from the presence of `users`
  ({connection user}): [{:user-id :name :color :connection :initials}],
  by name. A person with two tabs open is one viewer, followed through
  the connection with the lowest id."
  [users]
  (->> (sort-by (comp str key) users)
       (reduce (fn [m [connection user]]
                 (cond-> m (not (contains? m (:user-id user)))
                         (assoc (:user-id user) (assoc user :connection connection :initials (or (:emoji user) (initials (:name user)))))))
               {})
       vals
       (sort-by (juxt (comp str/lower-case #(or (:name %) "")) (comp str :user-id)))
       vec))

(defn online-text
  "Who is online, in words. Original: Udi."
  [viewers]
  (let [names (map #(or (not-empty (:name %)) "Someone") viewers)]
    (case (count names)
      1 (str (first names) " is online")
      2 (str (first names) " and " (second names) " are online")
      (str (count names) " other users online"))))
