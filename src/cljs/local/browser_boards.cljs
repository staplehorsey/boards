(ns local.browser-boards
  "Boards of your own before you have an account (docs/DISTRIBUTION.md, \"Boards in this
  browser\"). Someone who opens a share link can only look at what was shared with them. Here
  they can also make boards of their own, kept in their browser, then sign up or log in to bring
  them into their account:

  - On a share link, the sidebar has **Your own boards**: New board, and the boards they made
    before (the browser library: the local edition, local.library, on the server's own address).
  - **The browser library** is the local edition, opened on the server's address for someone not
    signed in (a visitor, or no one) who chose it (`chosen?`), or with `?browser` on the URL. Its
    sidebar links back to what was shared with them, and offers to sign up or log in; so do the
    prompts of what needs an account (local.sync-views).
  - **After logging in**, the app offers to bring those boards into the account: the library goes
    to the server as one `.boards` file (the server's import, as Import… does), into the
    workspace's My boards, and the browser's copy is then emptied (a copy of it is kept aside)."
  (:require [app.api :as api]
            [app.boot]
            [clojure.string :as str]
            [common.button :as button]
            [items.model :as model]
            [items.state :as items]
            [local.browser-db :as browser-db]
            [local.library :as library]
            [local.portability :as portability]
            [reagent.core :as r]
            [reagent.dom.client :as rdc]
            [uni.flow :as flow]
            [workspace.state.get]))

(def ^:private chosen-key "boards.browser-library")
(def ^:private shared-key "boards.shared-links")
(def ^:private offered-key "boards.browser-library-offered")

(defn- storage-get [k] (try (js/localStorage.getItem k) (catch :default _ nil)))
(defn- storage-set! [k v] (try (if (nil? v) (js/localStorage.removeItem k) (js/localStorage.setItem k v)) (catch :default _ nil)))

(defonce ^{:doc "The server's /app-config when this page is the browser library on the server's own
  address (someone without an account who chose it), else nil."}
  home (r/atom nil))

(defn chosen?
  "Whether this browser keeps boards of its own for someone without an account here."
  []
  (= "1" (storage-get chosen-key)))

(defn- param [k] (.get (js/URLSearchParams. js/location.search) k))

(defn requested?
  "Whether the URL asks for the browser library (`?browser`)."
  []
  (some? (param "browser")))

(defn- drop-params!
  "Takes `ks` off the URL."
  [& ks]
  (let [params (js/URLSearchParams. js/location.search)]
    (doseq [k ks] (.delete params k))
    (let [q (str params)]
      (js/history.replaceState nil "" (str js/location.pathname (when (seq q) (str "?" q)) js/location.hash)))))

;; ---------------------------------------------------------------------------
;; What was shared with them

(defn shared-links
  "The share links this browser opened without an account: [{:url :title}], the latest first."
  []
  (or (try (js->clj (js/JSON.parse (or (storage-get shared-key) "[]")) :keywordize-keys true)
           (catch :default _ nil))
      []))

(defn remember-shared!
  "Keeps share link `url` (titled `title`) to go back to from the browser library."
  [url title]
  (let [links (->> (shared-links) (remove #(= url (:url %))) (cons {:url url :title title}) (take 10) vec)]
    (storage-set! shared-key (js/JSON.stringify (clj->js links)))))

;; ---------------------------------------------------------------------------
;; Signing in

(defn- config [] (or @home @api/server-config))

(defn sign-up?
  "Whether this server lets anyone make an account: its sign-in (Zitadel) has a sign-up. The
  built-in sign-in makes accounts from invitations only."
  []
  (= "zitadel" (:auth (config))))

(defn log-in!
  "Goes to the server's sign-in (or sign-up), coming back to bring the browser's boards."
  []
  (let [base (or (:login-url (config)) "/auth/login")]
    (js/location.assign (str base (if (str/includes? base "?") "&" "?") "next=" (js/encodeURIComponent "/?bring=1")))))

;; ---------------------------------------------------------------------------
;; The library as saved

(defn- library-db
  "An app db with the library of saved snapshot `saved` (local.library), as app.boot loads it."
  [^js saved]
  (let [{saved-items :items} (library/read-snapshot saved)
        container? #(#{:workspace :section :trash :folder :file :multipage} (:item-type %))
        db (library/initial-db {} nil)
        db (reduce items/init-items-parent db (filter container? saved-items))]
    (as-> db db
      (reduce items/upsert-item db (filter container? saved-items))
      (reduce items/upsert-item db (remove container? saved-items)))))

(defn- boards-in [db]
  (filterv #(= :file (:item-type %)) (portability/export-items db nil)))

(defn saved-boards
  "A promise of {:saved (the snapshot, or nil) :db :boards (the boards and docs in it)}."
  []
  (-> (library/load-initial-snapshot)
      (.then (fn [saved]
               (if saved
                 (let [db (library-db saved)] {:saved saved :db db :boards (boards-in db)})
                 {:saved nil :boards []})))
      (.catch (fn [e] (js/console.warn "The boards in this browser can't be read" e) {:saved nil :boards []}))))

(defn- empty-library!
  "Empties the browser library, keeping its last snapshot aside (state/moved-<time>)."
  [^js saved]
  (let [now (js/Date.now)
        doc (clj->js (assoc (library/snapshot (library/initial-db {} nil) 0) :revision (max now (inc (.-revision saved)))))]
    (-> (browser-db/put-value "state" (str "moved-" now) saved)
        (.then #(browser-db/save-document doc))
        (.then (fn [_]
                 (try (js/localStorage.setItem library/storage-key (js/JSON.stringify doc)) (catch :default _))
                 (storage-set! chosen-key nil))))))

;; ---------------------------------------------------------------------------
;; Booting

(defn start-here!
  "This page is the browser library on server `cfg`'s address: the app boots as the local
  edition (app.api leaves server mode), and remembers the choice."
  [cfg]
  (reset! home cfg)
  (reset! api/server-config nil)
  (storage-set! chosen-key "1"))

(defn after-local-start!
  "The browser library is up, from snapshot `saved` (nil: none yet): `?browser=new` makes a
  board straight away, unless the library was empty (the app starts it with a new board)."
  [^js saved]
  (when @home
    (let [new? (= "new" (param "browser"))
          had-boards? (and saved (seq (boards-in (library-db saved))))]
      (drop-params! "browser")
      (when (and new? had-boards?) (flow/dispatch :app.boot/create-board nil)))))

;; ---------------------------------------------------------------------------
;; Views

(def ^:private fg-base "var(--us-fg-base-3a2db074)")
(def ^:private fg-subtle "var(--us-fg-subtle-ec02c4a4)")

;; The cards sit in the sidebar, which is elevated (dark in every mode): its own tokens.
(def ^:private card-style
  {:margin "4px 0" :padding "12px" :border-radius "8px" :display "flex" :flex-direction "column" :gap "8px"
   :background-color "var(--us-bg-navbar-hover-af98fb47)" :color "var(--us-fg-base-elevated-88b39708)"
   :font-size "13px" :font-weight 400 :line-height 1.4})

(def ^:private card-title {:font-size "14px" :font-weight 600})

(def ^:private card-text {:color "var(--us-fg-subtle-elevated-6097c6e0)" :margin 0})

(def ^:private link-style
  {:color "var(--us-fg-accent-blue-elevated-1bfd74b1)" :cursor "pointer" :text-decoration "none" :background "none"
   :border "none" :padding 0 :font "inherit" :text-align "left"})

(def ^:private row {:display "flex" :gap "8px" :flex-wrap "wrap"})

(defn- account-buttons []
  [:div {:style row}
   (when (sign-up?)
     [button/styled-button {:variant :primary :size :s :data-wc "browser-sign-up" :on-click log-in!} "Sign up"])
   [button/styled-button {:variant (if (sign-up?) :secondary :primary) :size :s :data-wc "browser-log-in" :on-click log-in!}
    "Log in"]])

(defn guest-card
  "On a share link, for someone without an account: boards of their own, in this browser."
  [workspace]
  (r/with-let [saved (r/atom nil)
               _ (.then (saved-boards) #(reset! saved (count (:boards %))))]
    (let [shared (flow/<sub :items.state/item (:shared-item-id workspace))
          new-board! (fn []
                       (when shared
                         (remember-shared! (str js/location.origin "/?item=" (:shared-item-id workspace)) (model/item-label shared)))
                       (storage-set! chosen-key "1")
                       (js/location.assign "/?browser=new"))]
      [:div {:style card-style :data-wc "browser-boards-card"}
       [:div {:style card-title} "Your own boards"]
       [:p {:style card-text}
        "Make boards of your own: they're kept in this browser. "
        (if (sign-up?)
          "Sign up any time to keep them in your account and share them."
          "Log in any time to keep them in your account and share them.")]
       [:div {:style row}
        [button/styled-button {:variant :primary :size :s :data-wc "browser-new-board" :on-click new-board!} "New board"]
        (when (pos? (or @saved 0))
          [button/styled-button {:variant :secondary :size :s :data-wc "browser-open"
                                 :on-click (fn [] (storage-set! chosen-key "1") (js/location.assign "/?browser=1"))}
           (str "Your boards (" @saved ")")])]
       [:div {:style {:display "flex" :gap "12px"}}
        (when (sign-up?) [:button {:type :button :style link-style :on-click log-in!} "Sign up"])
        [:button {:type :button :style link-style :data-wc "browser-card-log-in" :on-click log-in!} "Log in"]]])))

(defn local-card
  "In the browser library on a server's address: where the boards are, what was shared with
  them, and signing up or in."
  []
  (when @home
    [:div {:style card-style :data-wc "browser-library-card"}
     [:div {:style card-title} "Saved in this browser"]
     [:p {:style card-text}
      (if (sign-up?)
        "Sign up to keep your boards in your account, share them and work on them with others."
        "Log in to keep your boards in your account, share them and work on them with others.")]
     [account-buttons]
     (when-let [links (seq (shared-links))]
       [:div {:style {:display "flex" :flex-direction "column" :gap "4px" :margin-top "4px"}}
        [:div {:style {:font-weight 600}} "Shared with you"]
        (for [{:keys [url title]} links]
          ^{:key url} [:a {:style link-style :href url :data-wc "browser-shared-link"} (or (not-empty title) "Untitled")])])]))

;; ---------------------------------------------------------------------------
;; Bringing them in, once logged in

(defonce ^:private offer (r/atom nil))

(defn- own-workspace
  "The signed-in person's own workspace (not one they are a guest of): where the boards go."
  []
  (first (remove :guest (flow/sub @flow/app-db :workspace.state.get/workspaces))))

(defn- import-into!
  "Sends `.boards` file `bytes` to the server's import, into My boards of workspace `workspace-id`."
  [bytes workspace-id]
  (-> (js/fetch (str "/api/workspace.import?workspace-id=" workspace-id)
                #js {:method "POST" :credentials "same-origin"
                     :headers #js {"content-type" "application/octet-stream"} :body bytes})
      (.then (fn [^js res]
               (if (.-ok res)
                 (.json res)
                 (-> (.json res) (.catch (fn [_] #js {}))
                     (.then (fn [^js body] (throw (js/Error. (or (.-message body) "The server refused the boards")))))))))))

(defn- bring! [{:keys [saved db boards]}]
  (swap! offer assoc :busy? true :error nil)
  (-> (portability/export-file-of db nil)
      (.then (fn [{:keys [bytes]}] (import-into! bytes (:workspace-id (own-workspace)))))
      (.then (fn [_] (empty-library! saved)))
      (.then (fn [_] (reset! offer {:done (count boards)})))
      (.catch (fn [e] (swap! offer assoc :busy? false :error (or (.-message e) (str e)))))))

(defn- not-now! [{:keys [saved]}]
  (storage-set! offered-key (str (.-revision ^js saved)))
  (reset! offer nil))

(defn- offer-dialog []
  (when-let [{:keys [boards busy? error done] :as o} @offer]
    (let [workspace (:name (own-workspace))
          n (count boards)]
      [:div {:style {:position :fixed :inset 0 :z-index 10001 :display :flex :align-items :center :justify-content :center
                     :background "var(--us-bg-scrim-b86c3266)"}}
       [:div {:role :dialog :aria-modal true :aria-label "Your boards in this browser" :data-wc "bring-browser-boards"
              :style {:width "420px" :max-width "calc(100vw - 32px)" :box-sizing "border-box" :padding "24px"
                      :border-radius "10px" :background-color "var(--us-bg-modal-76872b93)" :color fg-base
                      :box-shadow "var(--us-shadow-strongest-elevated-382f72c9)" :font-size "14px" :line-height 1.4}}
        (if done
          [:<>
           [:h2 {:style {:font-size "18px" :font-weight 600 :margin "0 0 8px"}} "They're here"]
           [:p {:style {:margin "0 0 16px"}}
            (str (if (= 1 done) "Your board is" (str "Your " done " boards are")) " in My boards" (when workspace (str " of " workspace)) ".")]
           [:div {:style {:display :flex :justify-content :flex-end}}
            [button/styled-button {:variant :primary :size :s :on-click #(reset! offer nil)} "Done"]]]
          [:<>
           [:h2 {:style {:font-size "18px" :font-weight 600 :margin "0 0 8px"}} "Bring your boards along?"]
           [:p {:style {:margin "0 0 8px"}}
            (str "You made " (if (= 1 n) "a board" (str n " boards")) " in this browser before logging in. Add "
                 (if (= 1 n) "it" "them") " to My boards" (when workspace (str " of " workspace)) "?")]
           [:p {:style {:color fg-subtle :margin "0 0 16px"}}
            (str/join ", " (map model/item-label (take 4 boards))) (when (> n 4) (str " and " (- n 4) " more"))]
           (when error [:p {:role :alert :style {:color "var(--us-fg-accent-danger-b6a01cf0)" :margin "0 0 12px"}} error])
           [:div {:style {:display :flex :justify-content :flex-end :gap "8px"}}
            [button/styled-button {:variant :secondary :size :s :disabled? busy? :on-click #(not-now! o)} "Not now"]
            [button/styled-button {:variant :primary :size :s :disabled? busy? :data-wc "bring-browser-boards-add"
                                   :on-click #(bring! o)}
             (if busy? "Adding…" (str "Add " (if (= 1 n) "it" "them")))]]])]])))

(defonce ^:private offer-root (atom nil))

(defn offer-bring-in!
  "Signed in on the server: when this browser has boards made without an account, asks to bring
  them in (once per version of them, or again when the URL says `?bring`)."
  []
  (let [asked? (some? (param "bring"))]
    (when asked? (drop-params! "bring"))
    (when (or asked? (chosen?))
      (-> (saved-boards)
          (.then (fn [{:keys [saved boards] :as found}]
                   (when (and saved (seq boards) (own-workspace)
                              (or asked? (not= (str (.-revision ^js saved)) (storage-get offered-key))))
                     (when-not @offer-root
                       (let [el (js/document.createElement "div")]
                         (.append js/document.body el)
                         (reset! offer-root (rdc/create-root el))
                         (rdc/render @offer-root [offer-dialog])))
                     (reset! offer found))))))))
