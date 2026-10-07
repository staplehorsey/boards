(ns task.state.fields
  "The custom fields of a board's tasks: a Status with its options, and person
  fields. Built from the original's code (task.state: task-config Gtl,
  set-field, upsert-select-option, field-counts; the default config at
  main.js:505646); the offline reference never shows it, because it never
  gets the server config that turns the fields on.
  The config is kept in the task container's data, `:config {:fields
  {field-id field}}`; a field is `{:id :type :label {:text} :options
  {option-id {:id :label {:color :icon :text} :state}} :default-value
  :fallback-value}`, and its type is :status, :user-select or
  :user-multi-select. A task keeps its values in `:fields {field-id value}`: the
  id of the chosen option, a person's id, or a vector of them. The fields
  show on a task's page only when its container has a config (the server
  writes the default one into the containers it makes)."
  (:require [app.api :as api]
            [clojure.string :as str]
            [items.state :as items]
            [uni.flow :as flow]))

(def lead-id "Original: the Lead field's id." (uuid "67b6d8fd-b431-4753-a567-e85a6438fe99"))
(def member-id "Original: the Member field's id." (uuid "95f49438-78fe-4830-90ff-5341201ee47d"))
(def status-id "Original: the Status field's id." (uuid "6249b236-8200-49e9-ace8-482195362bd0"))

(defn- option [id color icon text state]
  [(uuid id) {:id (uuid id) :label {:color color :icon icon :text text} :state state}])

(def default-config
  "The config the original's server gives a task container: Status with six
  options (new tasks start at Early ideas; one whose option is gone shows as
  Active), and the person fields Lead and Member. Original: mgn, kgn, lgn
  (main.js:505646)."
  {:fields
   {status-id {:id status-id :type :status :label {:text "Status"}
               :fallback-value (uuid "dda07e8e-f6a6-40e1-bc5b-d5123b3014fe")
               :default-value (uuid "658656a2-2c75-41f7-9080-2d08361a9d4a")
               :options (into {} [(option "658656a2-2c75-41f7-9080-2d08361a9d4a" :silver "menu-square" "Early ideas" :unstarted)
                                  (option "4b6ff705-8a27-4e6f-b597-f82965b7d61b" :purple "pencil" "Being written" :unstarted)
                                  (option "c9824670-a34a-4df7-b382-b8232ae81a2c" :dark-green "e-check" "Ready to build" :unstarted)
                                  (option "dda07e8e-f6a6-40e1-bc5b-d5123b3014fe" :purple "bars" "Active" :started)
                                  (option "9661fe55-235e-4e9f-b096-64344584cd52" :green "check-simple" "Done" :done)
                                  (option "426ea77a-205c-4998-ab30-60fd3eaa51d7" :red "ban" "Cancelled" :done)])}
    lead-id {:id lead-id :type :user-select :label {:text "Lead"}}
    member-id {:id member-id :type :user-multi-select :label {:text "Member"}}}})

(defn container-config
  "The config of task container `container-id`. One that has none (a board
  made before the server wrote the default config) has the default one when
  there is a server; offline, none, and the fields don't show."
  [db container-id]
  (or (get-in (items/get-item db container-id) [:data :config])
      (when (api/server-mode?) default-config)))

(flow/reg-sub ::config (fn [db container-id] (container-config db container-id)))

(defn fields-of
  "The fields of `config` in the order the page shows them: the status first,
  then the others by label."
  [config]
  (sort-by (juxt #(if (= :status (:type %)) 0 1) #(get-in % [:label :text]))
           (vals (:fields config))))

(defn options-of
  "The options of a field in their order: by state (unstarted, started, done),
  those of a state as they were made (the default ones as the default config
  lists them, new ones after, by their :order)."
  [field]
  (let [rank {:unstarted 0 :started 1 :done 2}
        default (into {} (map-indexed (fn [i id] [id i]) (keys (:options (get-in default-config [:fields (:id field)])))))]
    (sort-by (juxt #(rank (:state %) 3) #(or (default (:id %)) (+ 100 (or (:order %) 0))) #(get-in % [:label :text]))
             (vals (:options field)))))

(defn field-value
  "The value task `task` has for `field`. The status of one that has none is
  the field's default option; one whose option was removed shows the field's
  fallback."
  [task field]
  (let [v (get-in task [:data :fields (:id field)])]
    (if (= :status (:type field))
      (cond (nil? v) (:default-value field)
            (contains? (:options field) v) v
            :else (:fallback-value field))
      v)))

(defn people-of
  "The ids of the people a person field of a task holds, as a vector."
  [task field]
  (let [v (field-value task field)]
    (cond (nil? v) [] (sequential? v) (vec v) (set? v) (vec v) :else [v])))

(defn- update-container
  "Changes the container with `f`, giving it the config it shows first."
  [db container-id f]
  (if-let [container (items/get-item db container-id)]
    (items/upsert-item-and-sync db (f (cond-> container
                                        (nil? (get-in container [:data :config])) (assoc-in [:data :config] (container-config db container-id)))))
    db))

(defn use-default-config
  "Gives the container the default config if it has none."
  [db container-id]
  (update-container db container-id #(assoc-in % [:data :config] (or (get-in % [:data :config]) default-config))))

(flow/reg-event ::use-default-config use-default-config)

(defn set-field
  "Sets the value of a field of a task; nil takes it off. A value that is
  the field's default is kept as it is (the page shows the same either way)."
  [db task-id field-id value]
  (if-let [task (items/get-item db task-id)]
    (items/upsert-item-and-sync
     db
     (if (nil? value)
       (update-in task [:data :fields] #(not-empty (dissoc % field-id)))
       (assoc-in task [:data :fields field-id] value)))
    db))

(flow/reg-event ::set-field set-field)

(defn toggle-person
  "Adds or takes off a person of a person field: a single person field takes
  the one chosen (choosing them again clears it), a multi-select one a set."
  [db task-id field user-id]
  (let [task (items/get-item db task-id)
        now (people-of task field)]
    (set-field db task-id (:id field)
               (if (= :user-multi-select (:type field))
                 (let [v (if (some #{user-id} now) (vec (remove #{user-id} now)) (conj now user-id))]
                   (not-empty v))
                 (when-not (= [user-id] now) user-id)))))

(flow/reg-event ::toggle-person
                (fn [db task-id container-id field-id user-id]
                  (let [field (get-in (container-config db container-id) [:fields field-id])]
                    (if field (toggle-person db task-id field user-id) db))))

(defn upsert-select-option
  "Adds an option to a field of the container's config, or changes the one
  with its id. `option` is `{:id :label {:text :color :icon} :state}`; a new one
  is made by the caller with a random id."
  [db container-id field-id option]
  (update-container db container-id
                    (fn [c]
                      (let [old (get-in c [:data :config :fields field-id :options (:id option)])]
                        (assoc-in c [:data :config :fields field-id :options (:id option)]
                                  (-> (merge old option)
                                      (update :label #(merge (:label old) %))))))))

(flow/reg-event ::upsert-select-option upsert-select-option)

(defn add-option
  "A new option with `text` (blank ones are not added); its state is started,
  its color the first not used."
  [db container-id field-id text]
  (let [text (str/trim (str text))]
    (if (str/blank? text)
      db
      (upsert-select-option db container-id field-id
                            {:id (random-uuid) :label {:text text :color :silver :icon "circle"} :state :started
                             :order (count (get-in (container-config db container-id) [:fields field-id :options]))}))))

(flow/reg-event ::add-option add-option)

(defn remove-select-option
  "Takes an option off a field. The tasks that had it show the field's
  fallback, and the field's default is moved to another option when it was the
  one gone."
  [db container-id field-id option-id]
  (update-container db container-id
                    (fn [c]
                      (let [path [:data :config :fields field-id]
                            c (update-in c (conj path :options) dissoc option-id)
                            field (get-in c path)
                            other (:id (first (options-of field)))]
                        (cond-> c
                          (= option-id (:default-value field)) (assoc-in (conj path :default-value) other)
                          (= option-id (:fallback-value field)) (assoc-in (conj path :fallback-value) other))))))

(flow/reg-event ::remove-select-option remove-select-option)

(defn field-counts
  "How many tasks of the container have each option of each field:
  {field-id {option-id n}}. Original: field-counts."
  [db container-id]
  (let [config (container-config db container-id)
        tasks (filter #(and (= :task (:item-type %)) (not (:deleted %))) (vals (items/children db container-id)))]
    (into {}
          (for [field (vals (:fields config)) :when (= :status (:type field))]
            [(:id field) (frequencies (map #(field-value % field) tasks))]))))

(flow/reg-sub ::field-counts (fn [db container-id] (field-counts db container-id)))
