(ns kassina.core
  "Start a server that renders the pages/ tree."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [kassina.cache :as cache]
            [kassina.csp :as csp]
            [kassina.reload :as reload]
            [kassina.router :as router]
            [org.httpkit.server :as http])
  (:gen-class))

(defn reload-enabled? []
  (not= "0" (System/getenv "KASSINA_RELOAD")))

(defn- html
  ([status body]
   (html status body "no-store" nil))
  ([status body cache-control]
   (html status body cache-control nil))
  ([status body cache-control nonce]
   {:status status
    :headers (cond-> {"Content-Type" "text/html; charset=utf-8"
                      "Cache-Control" cache-control
                      "Vary" "HX-Request, HX-Target, HX-History-Restore-Request, Kassina-Island"}
               nonce (merge (csp/header nonce)))
    :body body}))

(defn- escape [value]
  (-> (str value)
      (str/replace "&" "&amp;")
      (str/replace "<" "&lt;")
      (str/replace ">" "&gt;")
      (str/replace "\"" "&quot;")))

(defn- with-reload-script [body nonce]
  (if (str/includes? body "</body>")
    (str/replace body "</body>"
                 (str "<script src=\"/__kassina/reload.js\""
                      (when nonce (str " nonce=\"" nonce "\""))
                      "></script></body>"))
    body))

(defn- error-page [err]
  (str "<!DOCTYPE html>"
       "<html lang=\"en\"><head><meta charset=\"utf-8\" />"
       "<title>Reload failed</title></head>"
       "<body><p>Kassina could not render this page.</p><pre>"
       (escape (or (.getMessage err) (str (class err))))
       "</pre></body></html>"))

(defn- javascript [resource]
  {:status 200
   :headers {"Content-Type" "text/javascript; charset=utf-8"
             "Cache-Control" "no-store"}
   :body (slurp (io/resource resource))})

(defn- reload-js []
  (javascript "kassina/reload.js"))

(defn- htmx-js []
  (javascript "kassina/htmx.min.js"))

(defn- safe-doc-file [uri]
  (when (and (string? uri) (str/starts-with? uri "/docs/diagrams/"))
    (let [name (subs uri (count "/docs/diagrams/"))
          file (io/file "docs/diagrams" name)]
      (when (and (re-matches #"[A-Za-z0-9._-]+\.svg" name)
                 (.isFile file))
        file))))

(defn- diagram-response [uri]
  (when-let [file (safe-doc-file uri)]
    {:status 200
     :headers {"Content-Type" "image/svg+xml; charset=utf-8"
               "Cache-Control" "no-store"}
     :body (slurp file)}))

(defn- page-response [request reload?]
  (let [nonce (or (:nonce request) (csp/new-nonce))
        request (assoc request :nonce nonce)]
    (try
      (if-let [{:keys [status body config redirect headers session flash]} (router/handle request)]
        (if redirect
          (cond-> {:status 303
                   :headers (merge {"Location" redirect
                                    "Cache-Control" "no-store"}
                                   headers)
                   :body ""}
            (some? session) (assoc :session session)
            flash (assoc :flash flash))
          (let [status (or status 200)
                cache-control (if (= 200 status)
                                (cache/cache-control config {:reload? reload? :nonce? true})
                                "no-store")
                response (-> (html status
                                   (if (and reload? body) (with-reload-script body nonce) body)
                                   cache-control
                                   nonce)
                             (update :headers merge (or headers {})))]
            (cond-> response
              (cache/set-cookie? response) (assoc-in [:headers "Cache-Control"] "no-store")
              (some? session) (assoc :session session)
              flash (assoc :flash flash))))
        (html 404
              (str "<!DOCTYPE html>"
                   "<html lang=\"en\"><head><meta charset=\"utf-8\" />"
                   "<title>Not found</title></head>"
                   "<body><p>No page at this URL.</p></body></html>")
              "no-store"
              nonce))
      (catch Exception err
        (html 500 (error-page err) "no-store" nonce)))))

(defn handler
  ([request] (handler request (reload-enabled?)))
  ([request reload?]
   (let [uri (:uri request)]
     (cond
       (and reload? (= uri "/__kassina/events"))
       (reload/sse-handler request)

       (and reload? (= uri "/__kassina/reload.js"))
       (reload-js)

       (= uri "/__kassina/htmx.min.js")
       (htmx-js)

       :else
       (or (diagram-response uri)
           (page-response request reload?))))))

(defn- maybe-wrap-auth [handler]
  (if-let [wrap (try
                  (requiring-resolve 'kassina.auth/wrap)
                  (catch java.io.FileNotFoundException _ nil))]
    (do (println "Kassina auth enabled")
        (wrap handler))
    handler))

(defn -main [& _args]
  (let [port (Integer/parseInt (or (System/getenv "PORT") "8080"))
        reload? (reload-enabled?)
        app (maybe-wrap-auth #(handler % reload?))]
    (when reload?
      (reload/start! "pages")
      (println "Kassina reload watching pages/"))
    (http/run-server app {:port port :legacy-return-value? false})
    (println (str "Kassina listening on http://127.0.0.1:" port))
    @(promise)))
