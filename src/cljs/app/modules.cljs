(ns app.modules
  "Loads every feature namespace. Many register multimethod implementations
  and hooks as a side effect of loading, so they must be required even when
  nothing refers to them directly (the original shipped as one bundle)."
  (:require [ai.chat.state]
            [app.pane.layout.state]
            [app.pane.layout.views]
            [board.canvas.facet]
            [board.file]
            [board.connector.state.add]
            [board.keyboard]
            [board.movable.views.add]
            [board.object.state.bounds]
            [board.object.state]
            [board.present.primary.views]
            [board.viewport.state]
            [board.views.board]
            [color-mode.state]
            [debug.sidebar.state]
            [file.state.select]
            [file.state]
            [file.titlebar.views]
            [file.views.content]
            [items.state.imp]
            [items.views.content]
            [navbar.state]
            [red.color]
            [team.views.content]
            [theme.state.token]))
