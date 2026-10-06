(ns editor.core.model.emoji
  "Emoji in the editor's text. Text that is put in (typed, pasted) has its
  :shortcodes: made emojis. Original: the shortcode reading of the insert-text
  operation (KXb in editor.core.model.operations/apply-op, main.js:200571, 435380):
  a name between two colons that is an emoji's id is replaced by the emoji;
  anything else stays as it was.")

(defn native
  "The character of emoji `id` (or one of its aliases) in `emojis` (id ->
  emoji, as common.reactions.state.emoji keeps them) and `aliases` (alias ->
  id), or nil."
  [emojis aliases id]
  (let [emoji (or (get emojis id) (get emojis (get aliases id)))]
    (some-> emoji :skins first :native)))

(def ^:private shortcode-re #":([a-z0-9_+\-]+):")

(defn replace-shortcodes
  "`text` with each :shortcode: of a known emoji replaced by its character."
  [text emojis aliases]
  (if (and (seq emojis) (string? text) (re-find shortcode-re text))
    (loop [out "" s text]
      (if-let [[whole id] (re-find shortcode-re s)]
        (let [i (.indexOf s whole)]
          (if-let [n (native emojis aliases id)]
            (recur (str out (subs s 0 i) n) (subs s (+ i (count whole))))
            ;; Not an emoji: the colon that closed it may open the next one.
            (recur (str out (subs s 0 (inc i)) (subs whole 1 (dec (count whole)))) (subs s (+ i (dec (count whole)))))))
        (str out s)))
    text))
