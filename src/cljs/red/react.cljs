(ns red.react
  "React interop used by components: contexts and refs."
  (:require ["react" :as react]))

(defn create-context [display-name default-value]
  (doto (react/createContext default-value) (aset "displayName" display-name)))

(defn use-context [context] (react/useContext context))
(defn use-ref [initial] (react/useRef initial))

(defn provider
  "[provider {:context ctx :value v} & children]"
  [{:keys [context value]} & children]
  (into [:r> (.-Provider ^js context) #js {:value value}] children))

(defn use-state [initial] (react/useState initial))
(defn use-memo [f deps] (react/useMemo f deps))
(defn use-callback [f deps] (react/useCallback f deps))
(defn use-effect
  "Runs `f` after render; `f` may return a cleanup fn (nil otherwise)."
  [f deps]
  (react/useEffect (fn [] (let [cleanup (f)] (if (fn? cleanup) cleanup js/undefined))) deps))
(defn use-layout-effect [f deps]
  (react/useLayoutEffect (fn [] (let [cleanup (f)] (if (fn? cleanup) cleanup js/undefined))) deps))
