(ns items.sync.diff
  "The diff of an item's data against another version, and applying it. Original: qw and rw
  (main.js:192117, 192126), the shape the sync sends a changed item's :data in and applies the
  changes it hears in:

      {:nw {key nested-diff}   ; maps changed inside
       :ow {key value}         ; keys added or replaced
       :pw [key ...]}          ; keys removed

  A doc block's text is a map of one entry per character (:nodes), so two people typing into one
  paragraph change different keys, and both changes apply. The server applies a diff the same
  way to what it has (server/src/diff.rs); so does a client to what it hears.")

(defn- non-empty-map? [x] (and (map? x) (seq x) true))

(defn diff
  "The diff that makes `old` into `new` (maps), nil when they are equal."
  [old new]
  (when-not (identical? old new)
    (let [old (if (map? old) old {})
          new (if (map? new) new {})
          [nw ow pw] (reduce (fn [[nw ow pw] k]
                               (cond
                                 (not (contains? new k)) [nw ow (conj pw k)]
                                 :else
                                 (let [q (get old k ::none) r (get new k)]
                                   (cond
                                     (identical? q r) [nw ow pw]
                                     (= q r) [nw ow pw]
                                     (non-empty-map? r) [(assoc nw k (diff (if (map? q) q {}) r)) ow pw]
                                     :else [nw (assoc ow k r) pw]))))
                             [{} {} []]
                             (concat (keys new) (remove #(contains? new %) (keys old))))]
      (when (or (seq nw) (seq ow) (seq pw))
        (cond-> {}
          (seq nw) (assoc :nw nw)
          (seq ow) (assoc :ow ow)
          (seq pw) (assoc :pw pw))))))

(defn apply-diff
  "`data` with `d` (a diff) applied: the keys in :ow set, the maps in :nw changed inside, the
  keys in :pw gone. A map keeps its kind (a sorted one stays sorted)."
  [data d]
  (if (nil? d)
    data
    (let [data (if (map? data) data {})
          data (reduce-kv assoc data (:ow d))
          data (reduce-kv (fn [data k sub] (assoc data k (apply-diff (get data k) sub))) data (:nw d))]
      (reduce dissoc data (:pw d)))))

(defn merge-remote
  "What `local` becomes when the server's `remote` version arrives, `base` being the server's
  version this client last had: the remote version with the local changes (those of `local` over
  `base`) put back on it. What others changed elsewhere stays; what was changed here is as it is here
  (so a version that is only our own earlier write coming back changes nothing)."
  [base local remote]
  (apply-diff remote (diff base local)))
