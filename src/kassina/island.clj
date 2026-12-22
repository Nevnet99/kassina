(ns kassina.island
  "Read an island name from a request and reject unsafe names."
  (:require [clojure.string :as str]))

(def ^:private allowed-name #"[A-Za-z][A-Za-z0-9-]*")
(def ^:private reserved #{"load" "render" "action"})

(defn- header [request header-name]
  (or (get-in request [:headers (str/lower-case header-name)])
      (get-in request [:headers header-name])))

(defn- kassina-header [request]
  (header request "Kassina-Island"))

(defn- truthy-header? [request header-name]
  (= "true" (some-> (header request header-name) str str/lower-case)))

(defn htmx-request?
  "True when HTMX issued this request."
  [request]
  (truthy-header? request "HX-Request"))

(defn history-restore?
  "True when HTMX is restoring a history entry and needs a full page."
  [request]
  (truthy-header? request "HX-History-Restore-Request"))

(defn htmx-target-id
  "Return the island id from an HTMX HX-Target value such as div#notes-panel."
  [request]
  (when-let [target (header request "HX-Target")]
    (when-let [[_ id] (re-find #"#([A-Za-z][A-Za-z0-9-]*)$" (str target))]
      id)))

(defn requested
  "Return the island name from _island, Kassina-Island, or an HTMX target."
  [request]
  (let [named (or (get-in request [:params :_island])
                  (kassina-header request)
                  (when (and (htmx-request? request)
                             (not (history-restore? request)))
                    (htmx-target-id request)))]
    (when-not (str/blank? named)
      named)))

(defn header-request?
  "True when the client asked for a bare HTML slice."
  [request]
  (boolean
   (or (kassina-header request)
       (and (htmx-request? request)
            (not (history-restore? request))
            (htmx-target-id request)))))

(defn request-path
  "Return the request URI with its query string, if any."
  [request]
  (let [uri (or (:uri request) "/")
        query (:query-string request)]
    (if (seq query)
      (str uri "?" query)
      uri)))

(defn htmx-history-headers
  "History headers for an HTMX island response."
  [request status]
  (when (and (htmx-request? request)
             (not (history-restore? request)))
    (if (= 200 status)
      {"HX-Push-Url" (request-path request)}
      {"HX-Push-Url" "false"})))

(defn allowed?
  "True when name is a safe island function name."
  [name]
  (boolean
   (and (string? name)
        (re-matches allowed-name name)
        (not (contains? reserved name))
        (not (str/ends-with? name "!")))))

(defn declared?
  "True when the page config lists this island name."
  [page name]
  (boolean
   (and (allowed? name)
        (some #{name} (get-in page [:config :islands])))))
