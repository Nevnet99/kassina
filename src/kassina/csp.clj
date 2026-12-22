(ns kassina.csp
  "Per-response nonce and Content-Security-Policy for HTML pages."
  (:import [java.security SecureRandom]
           [java.util Base64]))

(def ^:private random (SecureRandom.))

(defn new-nonce
  "Return a fresh URL-safe nonce for one HTML response."
  []
  (let [bytes (byte-array 16)]
    (.nextBytes random bytes)
    (.encodeToString (.withoutPadding (Base64/getUrlEncoder)) bytes)))

(defn policy
  "CSP that allows Kassina scripts and styles only with this nonce.
  Google Fonts stay allowed because the docs layout imports them."
  [nonce]
  (str "default-src 'self'; "
       "script-src 'self' 'nonce-" nonce "'; "
       "style-src 'self' 'nonce-" nonce "' https://fonts.googleapis.com; "
       "font-src 'self' https://fonts.gstatic.com; "
       "img-src 'self' data:; "
       "connect-src 'self'; "
       "base-uri 'self'; "
       "form-action 'self'; "
       "frame-ancestors 'none'; "
       "object-src 'none'"))

(defn header
  "CSP header map for this nonce."
  [nonce]
  {"Content-Security-Policy" (policy nonce)})
