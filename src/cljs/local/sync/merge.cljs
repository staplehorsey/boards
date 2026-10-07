(ns local.sync.merge
  "The merge rules of syncing local boards with a server (local.sync;
  docs/DISTRIBUTION.md, \"Sync of local boards\"): item signatures that don't
  depend on map order, and `plan`, which decides from the base, the local
  items and the server's changes what a sync round applies, pushes, deletes
  and keeps as conflicts. Pure, so it is tested on its own."
  (:require [app.transit :as transit]
            [clojure.string :as str]
            [items.sync.wire :as wire]))
;; ---------------------------------------------------------------------------
;; Signatures: what an item's content is, independent of map order.

(defn canon
  "A string for `x` that is the same for equal values whatever the order of
  their maps' and sets' entries."
  [x]
  (cond
    (map? x) (str "{" (str/join "," (sort (map (fn [[k v]] (str (canon k) ":" (canon v))) x))) "}")
    (set? x) (str "#{" (str/join "," (sort (map canon x))) "}")
    (sequential? x) (str "[" (str/join "," (map canon x)) "]")
    (keyword? x) (str x)
    (string? x) (js/JSON.stringify x)
    (or (number? x) (boolean? x) (nil? x)) (str x)
    :else (transit/write x)))

(defn- cyrb53
  "cyrb53: a 53-bit hash of `s`, as base 36."
  [s]
  (let [h1 (volatile! (bit-xor 0xdeadbeef 0))
        h2 (volatile! (bit-xor 0x41c6ce57 0))]
    (dotimes [i (.-length s)]
      (let [c (.charCodeAt s i)]
        (vreset! h1 (js/Math.imul (bit-xor @h1 c) 2654435761))
        (vreset! h2 (js/Math.imul (bit-xor @h2 c) 1597334677))))
    (vreset! h1 (bit-xor (js/Math.imul (bit-xor @h1 (unsigned-bit-shift-right @h1 16)) 2246822507)
                         (js/Math.imul (bit-xor @h2 (unsigned-bit-shift-right @h2 13)) 3266489909)))
    (vreset! h2 (bit-xor (js/Math.imul (bit-xor @h2 (unsigned-bit-shift-right @h2 16)) 2246822507)
                         (js/Math.imul (bit-xor @h1 (unsigned-bit-shift-right @h1 13)) 3266489909)))
    (.toString (+ (* 4294967296 (bit-and 2097151 @h2)) (unsigned-bit-shift-right @h1 0)) 36)))

(defn signature
  "The signature of an item's content: its type, parent (\"root\" for a
  linked root, whose parent differs between here and the server), whether
  it's deleted, and its data."
  [item-type parent root? deleted? data]
  (cyrb53 (str (name item-type) "|" (if root? "root" (str parent)) "|" (boolean deleted?) "|" (canon data))))

(defonce ^:private local-sigs (js/WeakMap.))

(defn local-signature
  "`item`'s signature (cached per item value)."
  [item root?]
  (let [k (str root?)]
    (or (some-> (.get local-sigs item) (aget k))
        (let [sig (signature (:item-type item) (:parent-id item) root? (:deleted item) (:data item))
              cached (or (.get local-sigs item) (let [o #js {}] (.set local-sigs item o) o))]
          (aset cached k sig)
          sig))))

(defn remote-signature
  "The signature of wire item `w` (a JS object)."
  [^js w root?]
  (signature (keyword (aget w "item-type")) (aget w "parent-id") root? (aget w "deleted") (wire/decode-data (aget w "data"))))
;; ---------------------------------------------------------------------------
;; Merging

(defn wire-id [^js w] (uuid (aget w "item-id")))

(defn ours
  "The wire items of `remote` (in commit order) that concern linked items:
  known ones (`known`: ids), and new ones inside them."
  [remote known]
  (loop [[w & more] remote known known out []]
    (if-not w
      out
      (let [id (wire-id w)
            parent (some-> (aget w "parent-id") uuid)]
        (if (or (contains? known id) (contains? known parent))
          (recur more (conj known id) (conj out w))
          (recur more known out))))))

(defn plan
  "What a sync round does, from the base, the local items and the server's
  changes (`remote`, wire items that are ours). Pure; returns
  {:apply [wire] :conflicts [{:item-id :remote wire}] :push [item]
   :delete [{:item-id :type :parent}] :base base'}."
  [{:keys [base links]} local remote]
  (let [root? #(contains? links %)
        result (reduce
                (fn [acc ^js w]
                  (let [id (wire-id w)
                        rsig (remote-signature w (root? id))
                        b (get base id)
                        l (get local id)
                        lsig (when l (local-signature l (root? id)))
                        entry {:sig rsig :type (aget w "item-type") :parent (aget w "parent-id")}
                        local-changed? (if b (and l (not= lsig (:sig b))) (some? l))]
                    (cond
                      ;; Our own write coming back, or nothing new.
                      (and b (= rsig (:sig b))) acc
                      ;; Both sides already agree.
                      (and l (= lsig rsig)) (assoc-in acc [:base id] entry)
                      ;; Deleted here, edited there: the edit wins.
                      (and l (:deleted l) (not (aget w "deleted")))
                      (-> acc (update :apply conj w) (assoc-in [:base id] entry))
                      ;; Changed here and there: ours stays, theirs is kept.
                      local-changed? (-> acc
                                         (update :conflicts conj {:item-id id :remote w})
                                         (assoc-in [:base id] entry))
                      ;; Changed there only (or deleted here and edited there: restored).
                      :else (-> acc (update :apply conj w) (assoc-in [:base id] entry)))))
                {:apply [] :conflicts [] :base base}
                remote)
        applied (set (map wire-id (:apply result)))
        base (:base result)
        push (vec (for [[id item] local
                        :let [b (get base id)]
                        :when (and (not (applied id))
                                   (or (nil? b) (not= (:sig b) (local-signature item (root? id)))))]
                    item))
        ;; In the base, gone from here, and the server didn't just change it.
        delete (vec (for [[id b] base
                          :when (and (not (contains? local id)) (not (applied id)))]
                      (assoc b :item-id id)))]
    (assoc result :push push :delete delete)))

