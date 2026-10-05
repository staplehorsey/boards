(ns items.explorer.create.state
  "Whether a folder page's create buttons are usable. Original:
  items.explorer.create.state (Bni, Dni, Eni; main.js:354132-354151,
  508257-508266). Private teams without the feature
  (:items.shared-boards.state/private-team-without-feature?) and guests
  without file creation (:workspace.state.get/guest-without-file-creation-permissions?)
  don't exist locally."
  (:require [folder.multiselect.state]
            [items.state]
            [uni.flow :as flow]
            [workspace.state.get]))

(flow/reg-sub ::write-access?
              (fn [{:keys [viewer? item]}]
                (and (= :readwrite (:access item))
                     (not (and viewer? (= :section (:item-type item))))))
              (fn [item-id] {:viewer? [:workspace.state.get/viewer?] :item [:items.state/item item-id]}))

(flow/reg-sub ::new-file-banner-disabled?
              (fn [{:keys [write-access? multiselect?]}] (boolean (or (not write-access?) multiselect?)))
              (fn [item-id pane-id] {:write-access? [::write-access? item-id]
                                     :multiselect? [:folder.multiselect.state/multiselect? pane-id]}))

(flow/reg-sub ::viewer? identity [:workspace.state.get/viewer?])
