(ns board.multiplayer.anonymous
  "Someone on a board without a name (a visitor of a share link) is shown as an
  animal, as Google Docs does: \"Anonymous Otter\" with an otter for an avatar,
  in their color. Picked from their user id, so everyone sees the same animal for
  the same person, and they keep it from one visit to the next.")

(def animals
  [["Axolotl" "🦎"] ["Badger" "🦡"] ["Bat" "🦇"] ["Bear" "🐻"] ["Beaver" "🦫"] ["Bee" "🐝"]
   ["Bison" "🦬"] ["Butterfly" "🦋"] ["Camel" "🐫"] ["Cat" "🐱"] ["Chipmunk" "🐿️"] ["Crab" "🦀"]
   ["Deer" "🦌"] ["Dodo" "🦤"] ["Dolphin" "🐬"] ["Duck" "🦆"] ["Eagle" "🦅"] ["Elephant" "🐘"]
   ["Flamingo" "🦩"] ["Fox" "🦊"] ["Frog" "🐸"] ["Giraffe" "🦒"] ["Hedgehog" "🦔"] ["Hippo" "🦛"]
   ["Kangaroo" "🦘"] ["Koala" "🐨"] ["Ladybug" "🐞"] ["Lion" "🦁"] ["Llama" "🦙"] ["Lobster" "🦞"]
   ["Mammoth" "🦣"] ["Monkey" "🐒"] ["Moose" "🫎"] ["Octopus" "🐙"] ["Orangutan" "🦧"] ["Otter" "🦦"]
   ["Owl" "🦉"] ["Panda" "🐼"] ["Parrot" "🦜"] ["Peacock" "🦚"] ["Penguin" "🐧"] ["Rabbit" "🐰"]
   ["Raccoon" "🦝"] ["Rhino" "🦏"] ["Seal" "🦭"] ["Shark" "🦈"] ["Sloth" "🦥"] ["Snail" "🐌"]
   ["Squid" "🦑"] ["Swan" "🦢"] ["Tiger" "🐯"] ["Turtle" "🐢"] ["Unicorn" "🦄"] ["Whale" "🐳"]
   ["Wolf" "🐺"] ["Zebra" "🦓"]])

(defn animal
  "The animal of `user-id`: {:name \"Anonymous Otter\" :emoji \"🦦\"}."
  [user-id]
  (let [s (str user-id)
        ;; (A string hash: the id's characters, so any id picks the same animal everywhere.)
        h (reduce (fn [h c] (bit-and 0x7fffffff (+ (* 31 h) (.charCodeAt c 0)))) 7 s)
        [animal emoji] (nth animals (mod h (count animals)))]
    {:name (str "Anonymous " animal) :emoji emoji}))
