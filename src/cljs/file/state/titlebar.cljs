(ns file.state.titlebar
  "Whether a file's titlebar is hidden: true when any module that registers
  an input wants it hidden (presenting does). Original:
  :file.state.titlebar/hide-titlebar? (Zzd, main.js:461222)."
  (:require [uni.flow :as flow]))

(flow/reg-multi-sub ::hide-titlebar? (fn [inputs] (boolean (some identity (vals inputs)))))
