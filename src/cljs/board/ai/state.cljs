(ns board.ai.state
  "Generating ideas with AI from the selected mind map node: new nodes under
  it. Original: a0g (the sparkles button of the mind map's context bar).
  Our server writes the ideas with Claude (the ai.generate-ideas action, on
  when the server has ANTHROPIC_API_KEY); without it, or in the local app,
  the button stays disabled. The original also counts AI credits: there are
  none here."
  (:require [app.api :as api]
            [app.snackbar.state]
            [board.clipboard.state :as clipboard]
            [board.input.state :as input]
            [board.mindmap.state :as mindmap]
            [board.selection.state :as selection]
            [board.state.access]
            [board.undo.state :as undo]
            [clojure.string :as str]
            [uni.flow :as flow]))

(def ^:private ideas-count 5)

(flow/reg-sub ::available?
              ;; Whether this server writes ideas (the user's ai? flag).
              (fn [db] (boolean (get-in db [:user :ai?]))))

(flow/reg-sub ::generating? (fn [db] (boolean (::generating? db))))

(defn- node [db file-id id] (get-in db [:items file-id :woc :items id]))

(defn add-ideas
  "Adds a node for each of `ideas` under node `parent-id`, and selects the
  parent again."
  [db vk parent-id ideas]
  (if-let [parent (node db (:file-id vk) parent-id)]
    (-> (reduce (fn [db idea]
                  (-> (mindmap/add-child-node db vk parent-id :data {:content (clipboard/text-blocks idea)})
                      (input/unset-input-object-id)))
                db ideas)
        (selection/select-object vk (node db (:file-id vk) parent-id))
        (undo/reg-checkpoint))
    db))

(flow/reg-event ::add-ideas add-ideas)

(defn generate-ideas
  "Asks the server for ideas about the text of mind map node `id`, and adds
  them as its children."
  [db vk id]
  (let [file-id (:file-id vk)
        topic (some-> (node db file-id id) clipboard/object-text)
        existing (->> (vals (get-in db [:items file-id :woc :items]))
                      (filter #(and (not (:deleted %)) (= id (get-in % [:data :parent-object-id]))))
                      (map clipboard/object-text)
                      (remove str/blank?))]
    (if (or (::generating? db) (str/blank? topic) (not (get-in db [:user :ai?]))
            (not (flow/sub db :board.state.access/readwrite? vk)))
      db
      (do (-> (api/service! "ai.generate-ideas"
                            {:workspace-id (:active-workspace-id db) :topic topic :existing (vec existing)
                             :count ideas-count})
              (.then (fn [{:keys [ideas]}]
                       (flow/dispatch ::done)
                       (flow/dispatch ::add-ideas vk id ideas)))
              (.catch (fn [e]
                        (flow/dispatch ::done)
                        (flow/dispatch :app.snackbar.state/show-error
                                       (case (get-in e [:body :error])
                                         ;; No key yet: where to add one (Settings → AI).
                                         "ai-no-key" {:title "Add an AI key to generate ideas"
                                                      :description "Add your own key in Settings → My AI."}
                                         "ai-credits-exhausted" {:title "You’ve used all of your AI credits."}
                                         {:title "Couldn't generate ideas" :description "Try again in a moment."})))))
          (assoc db ::generating? true)))))

(flow/reg-event ::generate-ideas generate-ideas)
(flow/reg-event ::done (fn [db] (dissoc db ::generating?)))
