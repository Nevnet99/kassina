(ns kassina.auth
  "Optional signed sessions, current user, flash, and CSRF."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [kassina.request :as request])
  (:import [java.nio.charset StandardCharsets]
           [java.security MessageDigest]
           [java.util Base64]
           [javax.crypto Mac]
           [javax.crypto.spec SecretKeySpec]))

(def cookie-name "kassina.session")

(defn- secret []
  (or (System/getenv "KASSINA_SECRET")
      "kassina-dev-secret"))

(defn- b64 [bytes]
  (.encodeToString (Base64/getUrlEncoder) bytes))

(defn- unb64 [text]
  (.decode (Base64/getUrlDecoder) ^String text))

(defn- hmac [payload]
  (let [mac (Mac/getInstance "HmacSHA256")]
    (.init mac (SecretKeySpec. (.getBytes (secret) StandardCharsets/UTF_8) "HmacSHA256"))
    (b64 (.doFinal mac (.getBytes payload StandardCharsets/UTF_8)))))

(defn- sign [session]
  (let [payload (b64 (.getBytes (pr-str session) StandardCharsets/UTF_8))]
    (str payload "." (hmac payload))))

(defn- unsign [cookie]
  (when (and (string? cookie) (str/includes? cookie "."))
    (let [[payload sig] (str/split cookie #"\." 2)]
      (when (and payload sig
                 (MessageDigest/isEqual (.getBytes (hmac payload) StandardCharsets/UTF_8)
                                        (.getBytes sig StandardCharsets/UTF_8)))
        (try
          (edn/read-string (String. (unb64 payload) StandardCharsets/UTF_8))
          (catch Exception _ nil))))))

(defn- cookie-header [request]
  (or (get-in request [:headers "cookie"])
      (get-in request [:headers "Cookie"])))

(defn- read-cookie [request]
  (when-let [header (cookie-header request)]
    (some (fn [part]
            (let [part (str/trim part)]
              (when (str/starts-with? part (str cookie-name "="))
                (subs part (inc (count cookie-name))))))
          (str/split header #";"))))

(defn- new-token []
  (b64 (.getBytes (str (java.util.UUID/randomUUID)) StandardCharsets/UTF_8)))

(defn- load-session [request]
  (let [session (or (unsign (read-cookie request)) {})
        token (or (:csrf session) (new-token))
        flash (:flash session)
        session (-> session
                    (assoc :csrf token)
                    (dissoc :flash))]
    (assoc request
           :session session
           :user (:user session)
           :flash flash
           :csrf-token token
           :kassina/session-in (or (unsign (read-cookie request)) {}))))

(defn- set-cookie [session]
  (str cookie-name "=" (sign session)
       "; Path=/; HttpOnly; SameSite=Lax"))

(defn- csrf-ok? [request]
  (or (not= :post (:request-method request))
      (= (:csrf-token request) (get-in request [:params :_csrf]))))

(defn- forbidden []
  {:status 403
   :headers {"Content-Type" "text/html; charset=utf-8"
             "Cache-Control" "no-store"}
   :body "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\" /><title>Forbidden</title></head><body><p>Missing or invalid form token.</p></body></html>"})

(defn wrap
  "Read the session cookie, enforce CSRF on POST, and write the session back."
  [handler]
  (fn [request]
    (let [request (load-session (request/prepare request))]
      (if-not (csrf-ok? request)
        (forbidden)
        (let [response (handler request)
              session (cond-> (or (:session response) (:session request))
                        (:flash response) (assoc :flash (:flash response)))
              response (cond-> (dissoc response :session :flash)
                         (or (cookie-header request) (:user request) (:flash request))
                         (assoc-in [:headers "Cache-Control"] "no-store"))]
          (if (= session (:kassina/session-in request))
            response
            (-> response
                (assoc-in [:headers "Set-Cookie"] (set-cookie session))
                (assoc-in [:headers "Cache-Control"] "no-store"))))))))
