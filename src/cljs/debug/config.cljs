(ns debug.config
  "The developer's local config: an EDN map in localStorage under \"UNICONF\"
  ({:debug? true :pane {:debug? true} :canvas {:highlight-sprite-updates? true
  :outline-active-tiles? true}}), which the debug sidebar's Settings tab edits
  and the parts it switches read when they start (so a change needs a reload).
  Original: the local config of uni.core (gsm), read by the canvas's debug
  facet (vTh) and the pane's debug overlay (Tce)."
  (:require [red.storage :as storage]))

(def ^:private storage-key "UNICONF")

(defn read-config
  "The config map ({} when there is none or it can't be read)."
  []
  (let [c (storage/get-edn storage-key)] (if (map? c) c {})))

(defn config-get
  "The value at `path` of the config, `default` when it has none."
  ([path] (config-get path nil))
  ([path default] (get-in (read-config) path default)))

(defn set-config!
  "Sets `path` of the config to `value`; nil takes it out."
  [path value]
  (let [c (read-config)
        c (if (nil? value)
            (if (= 1 (count path)) (dissoc c (first path)) (update-in c (butlast path) dissoc (last path)))
            (assoc-in c path value))]
    (storage/set-edn storage-key c)))
