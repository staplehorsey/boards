(ns editor.multiplayer.views
  "Other people in a doc: where each has the caret and what they have selected,
  in their color with their name over the caret, and this client's own caret
  and selection shared with them through the presence of the doc (a presence
  message of the doc's id with :anchor and :focus, each [block-id offset]).
  Original: editor.multiplayer.state and editor.multiplayer.plugin (cursors,
  user-selection, notify-cursor)."
  (:require [account.state.user]
            [app.api :as api]
            [board.multiplayer.state :as mp]
            [editor.core.views.input]
            [items.realtime.state :as realtime]
            [items.state :as items]
            [page.model :as page-model]
            [page.state]
            [red.react :as react]
            [uni.flow :as flow :refer [<sub]]))

(defn- wire [[block-id offset]] [(str block-id) offset])

(defn- node-nodes [block-id] (get-in (items/get-item @flow/app-db block-id) [:data :nodes]))

(defn- wire-key
  "A caret as the character it follows: [block-id node-key], nil at the start of the block."
  [[block-id offset]]
  [(str block-id) (page-model/offset->key (node-nodes block-id) offset)])

(defn- sender*
  "Shares the caret and selection of the editor of doc `file-id`; renders nothing."
  [file-id]
  (let [{:keys [object-id anchor focus]} (<sub :editor.core.views.input/selection)
        user (<sub :account.state.user/user)
        name (or (not-empty (:name user)) (:email user))
        live? (and (api/server-mode?) (= object-id file-id) (vector? anchor) (vector? focus))]
    (react/use-effect
     (fn []
       (cond
         live? (realtime/send-presence! file-id {:name name :anchor (wire anchor) :focus (wire focus)
                                                 :anchor-key (wire-key anchor) :focus-key (wire-key focus)})
         ;; In the doc without a caret yet (a doc opened again doesn't take the keyboard): this
         ;; client is in the doc all the same, and hears the others' carets in it.
         (api/server-mode?) (realtime/send-presence! file-id {:name name}))
       js/undefined)
     #js [(pr-str anchor) (pr-str focus) (str name) (boolean live?)])
    ;; The caret is gone from the others' view with the doc. While it is open, the
    ;; others' carets in it are heard (its room: items.realtime.state/watch!).
    (react/use-effect
     (fn []
       (when (api/server-mode?) (realtime/watch! file-id))
       #(when (api/server-mode?)
          (realtime/unwatch! file-id)
          (realtime/send-presence! file-id {:name name})))
     #js [(str file-id)])
    nil))

(defn sender [file-id] [:f> sender* file-id])

(defn- dom-point
  "[text-node offset] of `offset` characters into block `block-id`: the end of its
  text when it is longer."
  [block-id offset]
  (when-let [block (js/document.querySelector (str "[data-wc=page-viewport] [data-block-id=\"" block-id "\"]"))]
    (let [walker (js/document.createTreeWalker block js/NodeFilter.SHOW_TEXT)]
      (loop [remaining offset last-node nil]
        (if-let [^js node (.nextNode walker)]
          (let [len (.-length (.-data node))]
            (if (<= remaining len)
              [node remaining]
              (recur (- remaining len) node)))
          (if last-node [last-node (.-length (.-data ^js last-node))] [block 0]))))))

(defn- round [x] (/ (js/Math.round (* 10 x)) 10))

(defn- point-range [node offset]
  (doto (js/document.createRange) (.setStart node offset) (.setEnd node offset)))

(defn- rects-of
  "{:caret {:left :top :height} :selection [{:left :top :width :height} …]} of the
  user `{:anchor :focus}`, in the coordinates of the element `base`."
  [^js base {:keys [anchor focus anchor-key focus-key]}]
  ;; A caret follows the character it was on (its node key) in the text as it is here, else it is at its offset.
  (let [at (fn [pos k] (if k [(first k) (page-model/key->offset (node-nodes (first k)) (second k))] pos))
        anchor (at anchor anchor-key)
        focus (at focus focus-key)]
   (when (and anchor focus)
    (let [[fnode foff :as fp] (dom-point (first focus) (second focus))
          [anode aoff :as ap] (dom-point (first anchor) (second anchor))]
      (when (and fp ap)
        (let [b (.getBoundingClientRect base)
              rel (fn [^js r] {:left (round (- (.-left r) (.-left b))) :top (round (- (.-top r) (.-top b)))
                               :width (round (.-width r)) :height (round (.-height r))})
              cr (let [r (.getBoundingClientRect (point-range fnode foff))]
                   (if (pos? (.-height r)) r (.getBoundingClientRect (or (.-parentElement ^js fnode) fnode))))
              forward? (<= (.compareBoundaryPoints (point-range anode aoff) js/Range.START_TO_START (point-range fnode foff)) 0)
              range (js/document.createRange)]
          (if forward?
            (do (.setStart range anode aoff) (.setEnd range fnode foff))
            (do (.setStart range fnode foff) (.setEnd range anode aoff)))
          {:caret (select-keys (rel cr) [:left :top :height])
           :selection (if (= anchor focus)
                        []
                        (vec (filter #(pos? (:width %)) (map rel (array-seq (.getClientRects range))))))}))))))

(defn- others*
  [file-id ^js interactive-ref]
  (let [users (<sub ::mp/file-users file-id)
        _ (<sub :page.state/doc file-id)
        [measured set-measured!] (react/use-state {})]
    ;; After every render: where the others' carets are now.
    (react/use-effect
     (fn []
       (when-let [base (.-current interactive-ref)]
         (let [now (into {} (keep (fn [[connection user]]
                                    (when-let [r (rects-of base user)] [connection r])))
                         users)]
           (when (not= now measured) (set-measured! now))))
       js/undefined)
     js/undefined)
    [:div {:data-wc "doc-presence" :aria-hidden true
           :style {:position :absolute :inset 0 :pointer-events :none :z-index 3 :overflow :hidden}}
     (for [[connection {:keys [caret selection]}] measured
           :let [{:keys [color name]} (get users connection)]
           :when color]
       ^{:key connection}
       [:<>
        (for [[i {:keys [left top width height]}] (map-indexed vector selection)]
          ^{:key i} [:div {:style {:position :absolute :left left :top top :width width :height height
                                   :background color :opacity 0.22 :border-radius "2px"}}])
        [:div {:data-wc "doc-caret" :style {:position :absolute :left (:left caret) :top (:top caret) :width "2px"
                                            :height (:height caret) :background color}}
         [:div {:style {:position :absolute :left "-1px" :bottom "100%" :padding "1px 5px" :border-radius "3px 3px 3px 0"
                        :background color :color "white" :font-size "11px" :line-height "14px" :font-weight 600
                        :font-family "Dinsical,system-ui,sans-serif" :white-space :nowrap}}
          (or name "Anonymous")]]])]))

(defn others
  "The carets and selections of the others in doc `file-id`, in a layer over the
  editor's box `interactive-ref` (a ref of the element they are placed in)."
  [file-id interactive-ref]
  [:f> others* file-id interactive-ref])
