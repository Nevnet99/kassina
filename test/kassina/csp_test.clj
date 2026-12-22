(ns kassina.csp-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [kassina.core :as core]
            [kassina.csp :as csp]))

(defn- nonce-from [response]
  (second (re-find #"nonce-([A-Za-z0-9_-]+)"
                   (get-in response [:headers "Content-Security-Policy"]))))

(deftest html-response-sets-nonce-csp
  (let [response (core/handler {:uri "/" :request-method :get} false)
        nonce (nonce-from response)
        policy (get-in response [:headers "Content-Security-Policy"])]
    (is (= 200 (:status response)))
    (is (string? nonce))
    (is (str/includes? policy (str "script-src 'self' 'nonce-" nonce "'")))
    (is (str/includes? policy (str "style-src 'self' 'nonce-" nonce "'")))
    (is (str/includes? (:body response) (str "nonce=\"" nonce "\"")))
    (is (str/includes? (:body response) (str "<style id=\"kassina-style\" nonce=\"" nonce "\"")))
    (is (= "no-store" (get-in response [:headers "Cache-Control"])))))

(deftest each-html-response-gets-a-fresh-nonce
  (let [first-nonce (nonce-from (core/handler {:uri "/" :request-method :get} false))
        second-nonce (nonce-from (core/handler {:uri "/" :request-method :get} false))]
    (is (string? first-nonce))
    (is (string? second-nonce))
    (is (not= first-nonce second-nonce))))

(deftest island-response-keeps-csp
  (let [response (core/handler {:uri "/examples/note"
                                :request-method :get
                                :headers {"hx-request" "true"
                                          "hx-target" "div#notes-panel"}}
                               false)]
    (is (= 200 (:status response)))
    (is (string? (nonce-from response)))
    (is (= "no-store" (get-in response [:headers "Cache-Control"])))))

(deftest policy-includes-nonce
  (is (str/includes? (csp/policy "abc") "'nonce-abc'")))
