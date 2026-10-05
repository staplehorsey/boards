(ns board.canvas.facets.debug
  "Sprite layer debugging switched on from the local config (the edn map in
  localStorage \"UNICONF\": {:canvas {:highlight-sprite-updates? true
  :outline-active-tiles? true}}). Original: vTh, with tTh/uTh (x1a)."
  (:require [board.canvas.facet :as facet]
            [cljs.reader :as reader]
            [red.storage :as storage]))

(defn- local-config
  "The local config. Original: gsm."
  []
  (try (some-> (storage/get-item "UNICONF") reader/read-string)
       (catch :default e (js/console.error "Error loading local config:" e) nil)))

(defn add [instance]
  (let [^js layer (:sprite-layer instance)
        f (facet/facet :debug)
        config (local-config)
        highlight? (boolean (get-in config [:canvas :highlight-sprite-updates?]))
        outline? (boolean (get-in config [:canvas :outline-active-tiles?]))]
    (facet/track! f :debug-settings
                  (fn []
                    (.setDebugHighlightSpriteUpdates layer highlight?)
                    (.setDebugOutlineActiveTiles layer outline?)
                    (.setDebugShowTileSize layer outline?)))
    (facet/add-facet instance f)))
