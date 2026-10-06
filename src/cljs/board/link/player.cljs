(ns board.link.player
  "The frame a video link plays in: over its card's picture, loaded from the provider's player
  (YouTube, Vimeo or Loom: nothing else is ever loaded in it). It goes when the card is no longer
  the selected object, when it is deleted, or on Escape. Original: HXg (main.js:312615-312650)
  with the allowed players EXg."
  (:require [board.link.embed :as embed]
            [board.link.object :as link]
            [board.link.state :as state]
            [board.selection.state]
            [board.viewport.state]
            [clojure.string :as str]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn player-src
  "The address of the player, which starts playing: `play-url` (kept without its scheme) with
  autoplay asked for before any fragment."
  [play-url]
  (let [[base fragment] (str/split play-url #"#" 2)]
    (str "https:" base (if (str/includes? base "?") "&" "?") "autoplay=1" (when fragment (str "#" fragment)))))

(defn player
  "The frame over the card being played, if any."
  [vk]
  (let [object (<sub ::state/playing-object vk)
        id (:item-id object)
        selected? (contains? (set (<sub :board.selection.state/selected-object-ids vk)) id)]
    (react/use-effect
     (fn []
       (when id
         (let [on-key (fn [^js e] (when (= "Escape" (.-key e)) (flow/dispatch ::state/stop)))]
           (js/document.addEventListener "keydown" on-key true)
           #(js/document.removeEventListener "keydown" on-key true))))
     #js [id])
    ;; The card put away (another object was picked) puts its video away.
    (react/use-effect
     (fn [] (when (and id (not selected?)) (flow/dispatch ::state/stop)) js/undefined)
     #js [id selected?])
    (when object
      (let [play-url (link/embed-url object)]
        (if-not (embed/playable-url? play-url)
          ;; (Not one of the players: nothing is loaded.)
          (do (js/console.warn "Not a video player:" play-url) nil)
          (let [picture (:picture (link/card-layout object))
                {:keys [x y width height]} (<sub :board.viewport.state/board->viewport-rect vk picture)]
            [:div {:data-wc "link-player"
                   :class (cx (css :position :absolute :pointer-events :auto :overflow :hidden))
                   :style {:left x :top y :width width :height height}}
             [:iframe {:src (player-src play-url)
                       :title (or (some-> (link/display-text object) not-empty) "Video")
                       :allow "autoplay; encrypted-media; picture-in-picture; fullscreen"
                       :allow-full-screen true
                       :referrer-policy "strict-origin-when-cross-origin"
                       :style {:width "100%" :height "100%" :border 0 :display :block}}]]))))))
