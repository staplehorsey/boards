(ns board.sidebar.templates.model
  "What the templates sidebar lists and when its tip shows. Original: Z5d with
  the groups O6d and Q6d, uYg and sYg (board.sidebar.templates.state).")

(def suggestion-limit
  "How many templates the sidebar suggests at most."
  8)

(def tourtip-min-height
  "The window is tall enough for the tip beside the toolbar above this."
  700)

(defn suggestions
  "The sidebar's templates from the `available` ones (items), in groups, each
  up to its size and the sidebar up to `suggestion-limit` in all: the ones
  last used (`recent-ids`, in the order of use), then the newest. Each carries
  the :track-group it came from. Original: Z5d with O6d and Q6d."
  [available recent-ids & [builtin]]
  (let [by-id (into {} (map (juxt :item-id identity)) (concat available builtin))
        groups [{:limit 3 :track-group :recently-used
                 :templates (keep by-id recent-ids)}
                {:limit 3 :track-group :new-boards
                 :templates (sort-by #(some-> (:created %) .getTime) > available)}
                ;; The built-in set, those for getting started first, stand for the standard library's group.
                {:limit 4 :track-group :standard
                 :templates (sort-by #(if (some #{:getting-started} (get-in % [:data :tags])) 0 1) builtin)}]]
    (loop [groups groups taken [] left suggestion-limit]
      (if (or (zero? left) (empty? groups))
        taken
        (let [{:keys [limit track-group templates]} (first groups)
              taken-ids (into #{} (map :item-id) taken)
              added (->> templates (remove #(taken-ids (:item-id %))) (take (min left limit))
                         (mapv #(assoc % :track-group track-group)))]
          (recur (rest groups) (into taken added) (- left (count added))))))))

(defn tall-enough?
  "Whether a window of `height` has room for the tip. Original: sYg."
  [height]
  (> (or height 0) tourtip-min-height))

(defn show-tourtip?
  "The tip shows once the sidebar was closed by hand, in a tall window. Original: uYg."
  [closed? tall?]
  (boolean (and closed? tall?)))
