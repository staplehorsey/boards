(ns board.object.state.render
  "Rendering objects again, e.g. after the theme's colors changed.
  Original: board.object.state.render (kJ, jDc; main.js:211144-211151,
  443183-443200)."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [items.state :as items]
            [uni.flow :as flow]))

(defn render-object-ids
  "Renders the objects `ids` of board `parent-id` again and saves them.
  Original: kJ (render-object-ids)."
  [db parent-id ids]
  (let [ctx (placeholder/render-context db parent-id)]
    (reduce (fn [db id]
              (if-let [object (get-in db (items/item-path parent-id id))]
                (upd/update-object db (render/render-object object ctx))
                db))
            db ids)))

(flow/reg-event ::render-object-ids render-object-ids)

(defn render-objects-with-colors
  "Renders every object of the board that uses one of the theme colors
  `color-keys` (as its color or text color), and the objects `ids`.
  Original: jDc (render-objects-with-colors)."
  [db parent-id color-keys ids]
  (let [colors (set color-keys)
        using (keep (fn [[id o]]
                      (when (and (= :object (:item-type o)) (not (:deleted o))
                                 (let [style (get-in o [:data :style])]
                                   (or (contains? colors (:color style)) (contains? colors (:text-color style)))))
                        id))
                    (items/children db parent-id))]
    (render-object-ids db parent-id (distinct (concat using ids)))))

(flow/reg-event ::render-objects-with-colors render-objects-with-colors)
