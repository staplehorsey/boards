(ns red.props
  "Helpers for components taking an optional props map before children.")

(defn split-props
  "[props children] from a component's args, where props is an optional leading map."
  [args]
  (if (map? (first args)) [(first args) (rest args)] [nil args]))
