(ns board.contextbar.state.root
  "The context bar's flags (first edit, forced sub-options), kept apart from
  board.contextbar.state so the input state can update them in the same
  event as the original does. Original: uVc, wVc, AVc.")

(defn- update-root [db f & args] (apply update db ::root f args))

(defn root [db] (::root db))

(defn set-first-edit?
  "Original: wVc."
  [db first-edit?]
  (if first-edit? (update-root db assoc :first-edit? true) (update-root db dissoc :first-edit?)))

(defn set-force-suboptions?
  "Original: AVc."
  [db force?]
  (if force? (update-root db assoc :force-suboptions? force?) (update-root db dissoc :force-suboptions?)))
