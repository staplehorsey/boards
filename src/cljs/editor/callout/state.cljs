(ns editor.callout.state
  "The look of a callout block of a doc: a color and an icon, kept on the
  callout's blocks as :callout-color (one of `colors`) and :callout-icon (an icon
  name). The button at the callout's left corner opens a menu to change them.
  Original: editor.callout.state (set-callout, update-callout) and
  editor.callout.plugin."
  (:require [editor.core.views.input :as input]
            [uni.flow :as flow]))

(def default-color "blue")
(def default-icon "alert-circle-i")

(def colors
  "The callout colors, in the menu's order: the color name and the hash its
  theme variables carry (--us-bg-callout-<name>-<hash>, --us-fg-callout-…)."
  [["silver" "69845ba3" "bc3917a5"]
   ["blue" "3a5b90a9" "9fafceff"]
   ["whimsy-blue" "5fe384fa" "03dd0103"]
   ["dark-purple" "322face5" "1a88d102"]
   ["purple" "6850bc33" "405bc5ea"]
   ["green" "874cf1ab" "6fd8987e"]
   ["dark-green" "8c92ead1" "d270c633"]
   ["brown" "b5be021a" "f7acdebd"]
   ["pale-red" "b38f2471" "39df094b"]
   ["red" "d313f877" "8d9e653a"]
   ["orange" "0712ebff" "a885fca1"]
   ["yellow" "156b1723" "e6138eb6"]])

(defn- hashes [color]
  (or (some #(when (= color (first %)) %) colors) (second colors)))

(defn background
  "The CSS value of the callout color `color`'s background."
  [color]
  (let [[c bg] (hashes color)] (str "var(--us-bg-callout-" c "-" bg ")")))

(defn foreground
  "The CSS value of the callout color `color`'s icon and rule."
  [color]
  (let [[c _ fg] (hashes color)] (str "var(--us-fg-callout-" c "-" fg ")")))

(flow/reg-sub ::open (fn [db] (::open db)))

(defn open
  "Opens the look menu of the callout that block `block-id` of doc `editor-id` starts."
  [db editor-id block-id]
  (assoc db ::open {:editor-id editor-id :block-id block-id}))

(flow/reg-event ::open open)

(defn close [db] (dissoc db ::open))

(flow/reg-event ::close close)

(defn callout-run
  "The ids of the blocks of the callout that starts at block `block-id`: it and
  the callout blocks that follow it."
  [o block-id]
  (let [blocks (input/sorted-blocks o)
        from (drop-while #(not= block-id (key %)) blocks)]
    (cons block-id (map key (take-while #(pos? (:callout-level (val %) 0)) (rest from))))))

(defn set-look
  "Gives the callout that starts at `block-id` the attributes `attrs`
  (:callout-color, :callout-icon)."
  [db vk editor-id block-id attrs]
  (if-let [o (input/object db vk editor-id)]
    (let [o' (reduce (fn [o id] (update-in o [:data :content id] merge attrs)) o (callout-run o block-id))]
      (-> (input/before-edit db o nil [[block-id 0] [block-id 0]])
          (input/save-object vk o')))
    db))

(flow/reg-event ::set-look set-look)
