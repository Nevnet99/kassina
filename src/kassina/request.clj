(ns kassina.request
  "Read query and form params onto a request map."
  (:require [clojure.string :as str])
  (:import [java.io InputStream]
           [java.net URLDecoder]
           [java.nio.charset StandardCharsets]))

(def ^:private max-body-bytes (* 1024 1024))

(defn- decode [value]
  (URLDecoder/decode (str value) StandardCharsets/UTF_8))

(defn parse-urlencoded
  "Parse an application/x-www-form-urlencoded string into a map of strings."
  [text]
  (if (str/blank? text)
    {}
    (reduce
     (fn [params pair]
       (if (str/blank? pair)
         params
         (let [idx (.indexOf pair "=")
               raw-key (if (neg? idx) pair (subs pair 0 idx))
               raw-val (if (neg? idx) "" (subs pair (inc idx)))
               key (decode raw-key)]
           (if (str/blank? key)
             params
             (assoc params (keyword key) (decode raw-val))))))
     {}
     (str/split text #"&"))))

(defn- read-body [body]
  (cond
    (nil? body) ""
    (string? body) body
    (instance? InputStream body)
    (let [bytes (.readNBytes ^InputStream body (inc max-body-bytes))]
      (when (> (alength bytes) max-body-bytes)
        (throw (ex-info "Form body is larger than 1 MB." {:bytes (alength bytes)})))
      (String. bytes StandardCharsets/UTF_8))
    :else (str body)))

(defn- form-body? [request]
  (let [content-type (str (or (get-in request [:headers "content-type"])
                              (get-in request [:headers "Content-Type"])
                              ""))]
    (or (str/blank? content-type)
        (str/starts-with? (str/lower-case content-type)
                          "application/x-www-form-urlencoded"))))

(defn prepare
  "Merge query and form params onto the request. Safe to call twice."
  [request]
  (if (:kassina/prepared request)
    request
    (let [method (or (:request-method request) :get)
          query (parse-urlencoded (:query-string request))
          form (if (and (= :post method) (form-body? request))
                 (parse-urlencoded (read-body (:body request)))
                 {})
          params (merge (:params request) query form)]
      (assoc request
             :request-method method
             :query-params query
             :form-params form
             :params params
             :kassina/prepared true))))
