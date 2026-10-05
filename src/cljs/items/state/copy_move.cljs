(ns items.state.copy-move
  "The destination picker's expanded rows and keyboard selection. Original:
  items.state.copy-move (Q2h-l3h, main.js:343695-343772, 503432-503447).

      {::expanded {nav-key bool}
       ::selected-element {:section-key :item-key :nav-key :action?}}

  A row is identified by its nav key (its data-nav attribute)."
  (:require [items.state]
            [uni.flow :as flow]))

(def picker-id
  "The picker's element id. Original: g3h."
  (str (gensym "copy-move")))

(flow/reg-sub ::expanded-root ::expanded)
(flow/reg-sub ::expanded? (fn [expanded nav-key] (boolean (get expanded (str nav-key)))) [::expanded-root])

(flow/reg-event ::toggle (fn [db nav-key] (update-in db [::expanded nav-key] not)))
(flow/reg-event ::expand (fn [db nav-key] (assoc-in db [::expanded nav-key] true)))
(flow/reg-event ::collapse (fn [db nav-key] (assoc-in db [::expanded nav-key] false)))
(flow/reg-event ::collapse-all (fn [db] (update db ::expanded empty)))

(flow/reg-sub ::selected-element ::selected-element)
(flow/reg-sub ::selected-action? :action? [::selected-element])
(flow/reg-sub ::selected-element? (fn [el nav-key] (= (:nav-key el) nav-key)) [::selected-element])
(flow/reg-sub ::selected-nav-key :nav-key [::selected-element])
(flow/reg-sub ::selected-item-id (fn [el] (some-> (:item-key el) uuid)) [::selected-element])
(flow/reg-sub ::selected-item identity [:items.state/item [::selected-item-id]])

(flow/reg-event ::reset-selected-item (fn [db] (dissoc db ::selected-element)))

(defn element-data
  "A row element's identity, from its data attributes. Original: f3h."
  [^js el]
  (let [d (.-dataset el)]
    {:section-key (.-section d) :item-key (.-item d) :nav-key (.-nav d) :action? (= "true" (.-action d))}))

(defn select-item [db element] (assoc db ::selected-element element))

(flow/reg-event ::select-item select-item)

(defn- elements
  "The picker's rows in document order. Original: h3h."
  []
  (map element-data (array-seq (js/document.querySelectorAll (str "#" picker-id " [data-nav]")))))

(defn- scroll-into-view!
  "Original: i3h."
  [nav-key]
  (some-> (js/document.querySelector (str "[data-nav='" nav-key "']"))
          (.scrollIntoView #js {:block "nearest"})))

(defn- select-sibling [db els]
  (let [current (::selected-element db)
        next-el (or (when current (second (drop-while #(not= (:nav-key %) (:nav-key current)) els)))
                    (first els))]
    (when next-el (scroll-into-view! (:nav-key next-el)))
    (if next-el (select-item db next-el) db)))

;; Original: k3h.
(flow/reg-event ::select-next-item (fn [db] (select-sibling db (elements))))
;; Original: l3h.
(flow/reg-event ::select-prev-item (fn [db] (select-sibling db (reverse (elements)))))
