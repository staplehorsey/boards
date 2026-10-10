(ns red.keyboard
  "Key bindings. A binding maps a keystring (\"defmod-shift-z\", or a sequence
  \"g t\") to handlers under a context key; one window keydown listener walks
  the bound key sequences. A handler (fn [event keys]) that returns truthy
  consumes the key (preventDefault). Original: red.keyboard
  (main.js:213500-213670, 445538-445560)."
  (:require [clojure.string :as str]
            [reagent.core]
            [red.platform :as platform]
            [uni.flow :as flow]))

(def ^:private modifier-names
  {"option" :alt "super" :meta "win" :meta "shift" :shift "alt" :alt "control" :ctrl "cmd" :meta "meta" :meta
   "ctrl" :ctrl "defmod" (if platform/mac? :meta :ctrl)})

(def ^:private no-modifiers {:shift false :ctrl false :alt false :meta false})

(def ^:private code-names
  {"BracketLeft" "[" "BracketRight" "]" "Period" "." "Equal" "=" "Slash" "/" "Semicolon" ";" "Backquote" "`"
   "Minus" "-" "Comma" "," "Escape" "esc" "CapsLock" "caps" "NumpadAdd" "+" "NumpadSubtract" "-" "Backslash" "\\"
   "NumpadMultiply" "*" "NumpadDecimal" "." "NumpadDivide" "/" "Quote" "'"})

(def ^:private navigation-keys #{"PageDown" "ArrowUp" "ArrowDown" "End" "ArrowRight" "ArrowLeft" "PageUp" "Home"})

(defn key-name
  "The keystring name of the key of a keyboard event (\"a\", \"up\", \"esc\", \"[\")."
  [^js e]
  (let [k (.-key e) which (.-which e) code (.-code e)]
    (cond
      (= "Meta" k) "cmd"
      (= "Control" k) "ctrl"
      (contains? #{"Alt" "AltGraph"} k) "alt"
      (= "Shift" k) "shift"
      (= "Backspace" k) "backspace"
      (= "Delete" k) "delete"
      (contains? navigation-keys k) (str/lower-case (str/replace k #"^Arrow" ""))
      (<= 65 which 90) (str/lower-case (js/String.fromCharCode which))
      (contains? #{"]" "["} k) k
      (contains? code-names code) (code-names code)
      :else (or (some-> code (str/replace #"^(Arrow|Intl|Numpad|Digit|Key)" "") str/lower-case not-empty)
                "Unidentified"))))

(defn parse-keystring
  "\"defmod-shift-z\" -> {:key \"z\" :shift true :ctrl true …} (\"-\" alone is a key)."
  [s]
  (let [parts (str/split s #"-(?!$)")]
    (reduce (fn [desc m]
              (if-let [modifier (modifier-names m)]
                (assoc desc modifier true)
                (throw (ex-info (str "Unknown modifier '" m "' in keystring '" s "'") {}))))
            (assoc no-modifiers :key (peek parts))
            (pop parts))))

(defn event-keys
  "The key descriptor of a keyboard event."
  [^js e]
  {:shift (.-shiftKey e) :ctrl (.-ctrlKey e) :alt (.-altKey e) :meta (.-metaKey e) :key (key-name e)})

;; {[desc …] (handler …), :contexts {context {[desc …] (handler …)}}}, latest handler first
(defonce ^:private bindings (atom {}))
(defonce ^:private pending (atom []))

(defn- bind [state context keystring handler]
  (let [path (mapv parse-keystring (str/split keystring #" "))]
    ;; Handlers collect in lists, so the latest bound runs first (as the
    ;; original's conj onto nil does).
    (-> state
        (update path conj handler)
        (update-in [:contexts context path] conj handler))))

(defn- unbind [state context]
  (reduce-kv (fn [state path handlers]
               (let [remove? (set handlers)]
                 (update state path #(doall (remove remove? %)))))
             (update state :contexts dissoc context)
             (get-in state [:contexts context])))

(defn bind!
  "Binds `handler` to `keystring` under `context` (unbound together later)."
  [context keystring handler]
  (swap! bindings bind context keystring handler)
  nil)

;; While a modal binding set is mounted, the bindings made before it are put
;; aside here (bottom first); keyboard modes keep binding into the bottom one.
;; Original: iNc (and jNc, the active bindings).
(defonce ^:private modal-stack (atom []))

(defn push-modal!
  "Puts the current bindings aside, so only bindings made from now on apply.
  Original: hWm's :modal? mount."
  []
  (swap! modal-stack conj @bindings)
  (reset! bindings {})
  nil)

(defn pop-modal!
  "Brings back the bindings put aside by the last `push-modal!`."
  []
  (when-let [saved (peek @modal-stack)]
    (swap! modal-stack pop)
    (reset! bindings saved))
  nil)

(defn modal?
  "Whether a modal binding set is mounted."
  []
  (boolean (seq @modal-stack)))

(defn bind-mode!
  "`bind!` for keyboard modes: while a modal binding set is mounted, into the
  bindings put aside first. Original: kNc."
  [context keystring handler]
  (if (seq @modal-stack)
    (swap! modal-stack update 0 bind context keystring handler)
    (swap! bindings bind context keystring handler))
  nil)

;; {context [[type listener] …]}: window events (copy, cut, paste) bound like keys.
(defonce ^:private window-listeners (atom {}))

(defn bind-window-event!
  "Calls `handler` (fn [event nil]) on window event `type` under `context`."
  [context type handler]
  (let [f (fn [e] (handler e nil))]
    (.addEventListener js/window type f)
    (swap! window-listeners update context (fnil conj []) [type f])
    nil))

(defn- unbind-window-events! [context]
  (doseq [[type f] (get @window-listeners context)] (.removeEventListener js/window type f))
  (swap! window-listeners dissoc context))

(defn unbind! [context]
  (swap! bindings unbind context)
  (unbind-window-events! context)
  nil)

(defn unbind-mode!
  "`unbind!` for keyboard modes (see `bind-mode!`). Original: lNc."
  [context]
  (if (seq @modal-stack)
    (swap! modal-stack update 0 unbind context)
    (swap! bindings unbind context))
  (unbind-window-events! context)
  nil)

(defn- prefix? [state path] (some (fn [k] (and (vector? k) (> (count k) (count path)) (= path (subvec k 0 (count path))))) (keys state)))

(defn handle-keydown!
  "Runs the handlers bound to the key sequence ending with `e`."
  [^js e]
  (let [state @bindings
        path (conj @pending (event-keys e))
        handlers (get state path)]
    (cond
      (seq handlers)
      (do (reset! pending [])
          (when (some (fn [h] (h e path)) handlers)
            (.preventDefault e)
            true))

      (prefix? state path) (reset! pending path)
      :else (reset! pending []))))

(defonce ^:private listener
  (.addEventListener js/window "keydown"
                     (fn [^js e]
                       (when (.-key e)
                         ;; The bindings read the db: the events the keys before this one queued
                         ;; apply first, as they would have between two keys typed slowly.
                         (flow/flush-pending!)
                         (handle-keydown! e)))
                     false))

;; ---------------------------------------------------------------------------
;; Keys held down. Original: yNc with its window keydown, keyup, blur and
;; mousedown listeners (main.js:445547-445561).

(defonce ^{:doc "Names of the keys held down. Original: yNc."} keys-down (reagent.core/atom #{}))

(defn- clear-keys-down! [& _] (reset! keys-down #{}))

(defonce ^:private keys-down-listeners
  (let [defmod (if platform/mac? "cmd" "ctrl")]
    (.addEventListener js/window "keydown" (fn [^js e] (swap! keys-down conj (key-name e))))
    (.addEventListener js/window "keyup"
                       (fn [^js e]
                         ;; On a Mac, keys released while cmd is down send no keyup.
                         (if (and platform/mac? (= "cmd" (key-name e)))
                           (clear-keys-down!)
                           (swap! keys-down disj (key-name e)))))
    (.addEventListener js/window "blur" clear-keys-down!)
    (.addEventListener js/window "mousedown"
                       (fn [^js e]
                         (when (and (contains? @keys-down defmod) (not (if platform/mac? (.-metaKey e) (.-ctrlKey e))))
                           (swap! keys-down disj defmod))
                         (when (and (contains? @keys-down "shift") (not (.-shiftKey e)))
                           (swap! keys-down disj "shift"))))
    true))

(flow/reg-sub ::keys-down (fn [_] @keys-down))
(flow/reg-sub ::key-down?
              ;; Original: wNc; "defmod" is cmd on a Mac, else ctrl.
              (fn [ks k]
                (let [k (name k)]
                  (contains? ks (if (= "defmod" k) (if platform/mac? "cmd" "ctrl") k))))
              [::keys-down])
(flow/reg-sub ::specific-keys-down? (fn [ks k] (= (set k) ks)) [::keys-down])
