(ns editor.core.views.field
  "A text field that sits in a doc's editable content (the embed block's field,
  an image's caption): the content's native listeners (input, copy, paste,
  composition) would take what is typed in it, so they never hear of it.")

(defn keep-native-events!
  "Ref callback of the field element: its events stop at it. `on-input`, when
  given, is called with the field's value on each input (React's onChange
  would never see the event once it stops)."
  [^js el on-input]
  (when (and el (not (.-keepsNativeEvents el)))
    (set! (.-keepsNativeEvents el) true)
    (doseq [type ["beforeinput" "copy" "cut" "paste" "compositionstart" "compositionend"]]
      (.addEventListener el type (fn [^js e] (.stopPropagation e))))
    (.addEventListener el "input" (fn [^js e]
                                    (when on-input (on-input (.-value el)))
                                    (.stopPropagation e)))))
