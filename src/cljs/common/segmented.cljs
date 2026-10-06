(ns common.segmented
  "A row of buttons of which one is chosen. Original: $W.K5 with its buttons rJg
  (main.js:489384, 307646)."
  (:require [uni.core :refer [cx]]))

(def ^:private container-size-class
  {:xs "us-5efcd478" :s "us-9053402b" :m "us-62959442" :l "us-b7345399"})

(def ^:private button-size-class
  {:xs "us-d69cfc10" :s "us-a503f212" :m "us-04f23940" :l "us-84b8c803"})

(def ^:private state-class
  "By [variant active? elevated?]. Original: sbn."
  {[:inactive false false] "us-b59a932f" [:inactive false true] "us-714f15b5"
   [:secondary true false] "us-747d632c" [:secondary true true] "us-caf69aba"
   [:primary true false] "us-65a84ea2" [:primary true true] "us-9d56a754"})

(def ^:private tint-class
  "The color of the chosen button of a primary control, by [tint elevated?]. Original: pJg."
  {[:blue true] "us-249db5cc" [:purple true] "us-4282c6d9" [:green false] "us-12b4fb76" [:green true] "us-a2adb5f5"})

(defn- button
  "Original: rJg."
  [{:keys [active? variant elevated? tint size disabled? on-click props]} label]
  (let [state (state-class [(if active? variant :inactive) (boolean active?) (boolean elevated?)])]
    [:button (merge {:type :button :role :radio :aria-checked (boolean active?) :disabled disabled?
                     :class (cx "us-24629d89" (button-size-class size) state
                                (when (and active? (= :primary variant)) (tint-class [tint (boolean elevated?)]))
                                (:class props))
                     :on-click (when-not active? on-click)}
                    (dissoc props :class))
     label]))

(defn segmented
  "{:options [{:label :value :props :disabled?}] :value :on-change :variant (:primary or :secondary)
  :tint :size (:xs to :l) :allow-none? :elevated? :disabled? :class :style}. `on-change` is called with
  the value of the button pressed. Original: $W.K5."
  [{:keys [options value on-change variant tint size elevated? disabled? allow-none? class style]
    :or {size :xs variant :primary tint :green}}]
  (let [values (set (map :value options))
        chosen (if (or (contains? values value) allow-none?) value (:value (first options)))]
    (into [:div {:role :radiogroup
                 :class (cx (if elevated? "us-f39d3886" "us-84ddd689") (container-size-class size) class)
                 :style style}]
          (for [{:keys [label value] :as option} options]
            ^{:key (if (nil? value) "nil" value)}
            [button {:active? (= value chosen) :variant variant :elevated? elevated? :tint tint :size size
                     :disabled? (or (:disabled? option) disabled?) :props (:props option)
                     :on-click #(when on-change (on-change value))}
             label]))))
