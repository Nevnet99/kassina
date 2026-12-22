(ns kassina.action
  "Run a page POST action and read its result."
  (:require [clojure.string :as str]
            [kassina.page :as page]))

(def ^:private allowed-action #"([A-Za-z][A-Za-z0-9]*!|action)")

(defn action-name
  "Return the action to run, or nil."
  [request page]
  (let [named (get-in request [:params :_action])
        chosen (cond
                 (not (str/blank? named)) named
                 (page/fn-var page 'action) "action"
                 :else nil)]
    (when chosen
      (when-not (re-matches allowed-action chosen)
        (throw (ex-info (str "Unknown action: " chosen)
                        {:action chosen :status 405})))
      chosen)))

(defn- safe-redirect? [url]
  (and (string? url)
       (str/starts-with? url "/")
       (not (str/starts-with? url "//"))))

(defn interpret
  "Turn an action return value into a redirect or a re-render map."
  [result uri]
  (cond
    (nil? result)
    {:redirect uri}

    (string? result)
    (if (safe-redirect? result)
      {:redirect result}
      (throw (ex-info "Redirect must be a path that starts with /." {:redirect result})))

    (map? result)
    (if-let [url (:redirect result)]
      (if (safe-redirect? url)
        (cond-> {:redirect url}
          (contains? result :session) (assoc :session (:session result))
          (:flash result) (assoc :flash (:flash result)))
        (throw (ex-info "Redirect must be a path that starts with /." {:redirect url})))
      {:render result})

    :else
    (throw (ex-info "An action must return a path, a map, or nil."
                    {:result result}))))

(defn run
  "Call the page action. Returns {:redirect url} or {:render data}."
  [page request]
  (if-let [chosen (action-name request page)]
    (if (page/fn-var page chosen)
      (interpret (page/call page chosen request) (:uri request))
      (throw (ex-info (str "This page has no action named " chosen ".")
                      {:action chosen :status 405})))
    (throw (ex-info "This page has no POST action." {:status 405}))))
