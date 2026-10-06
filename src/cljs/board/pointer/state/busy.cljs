(ns board.pointer.state.busy
  "Whether a pointer operation is under way (selection chrome and bars hide
  meanwhile). Original: board.pointer.state.busy (U2, AXc; main.js:211706,
  443582-443600): a multi-sub whose inputs the operations' namespaces add.
  Moving objects, resizing them, measuring, dragging out a selection rect
  (B0c, in board.selection.views) and resizing and dragging table columns and
  rows (vhf, iof, in board.table.ops) are registered. Compound drags (KCh) wait
  for the endpoint drags of board.compound.drag."
  (:require [uni.flow :as flow]))

(flow/reg-multi-sub ::busy-operations
                    ;; Original: AXc, the operations whose input is on.
                    (fn [inputs] (into #{} (keep (fn [[k v]] (when v k))) inputs)))

(flow/reg-sub ::pointer-busy?
              ;; Original: U2, optionally not counting the operations `except`.
              (fn [ops & [except]] (boolean (seq (apply disj ops except))))
              [::busy-operations])
