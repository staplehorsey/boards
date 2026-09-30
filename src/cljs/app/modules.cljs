(ns app.modules
  "Loads every feature namespace. Many register multimethod implementations
  and hooks as a side effect of loading, so they must be required even when
  nothing refers to them directly (the original shipped as one bundle)."
  (:require [ai.chat.state]
            [app.pane.layout.state]
            [app.pane.layout.views]
            [debug.sidebar.state]
            [board.file]
            [file.state]
            [file.state.select]
            [items.state.imp]
            [navbar.state]))
