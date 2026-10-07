(ns desktop.window
  "Which desktop window this is (File → New Window, local.windows): the main
  one has no ?window= in its address.")

(defn window-key
  "This window's key: nil for the main window, else its ?window= value."
  []
  (when (exists? js/location)
    (not-empty (.get (js/URLSearchParams. js/location.search) "window"))))

(defn secondary? [] (some? (window-key)))
