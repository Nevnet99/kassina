(ns kassina.auth-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [kassina.auth :as auth]
            [kassina.core :as core]))

(defn- cookie-from [response]
  (some-> (get-in response [:headers "Set-Cookie"])
          (str/split #";" 2)
          first))

(deftest default-handler-does-not-set-a-session-cookie
  (let [response (core/handler {:uri "/examples/session" :request-method :get} false)]
    (is (= 200 (:status response)))
    (is (nil? (get-in response [:headers "Set-Cookie"])))
    (is (str/includes? (:body response) "clojure -M:auth:serve"))))

(deftest auth-wrap-sets-session-and-csrf
  (let [handler (auth/wrap #(core/handler % false))
        response (handler {:uri "/examples/session" :request-method :get})]
    (is (= 200 (:status response)))
    (is (str/includes? (get-in response [:headers "Set-Cookie"]) "kassina.session="))
    (is (str/includes? (:body response) "name=\"_csrf\""))))

(deftest post-without-csrf-is-forbidden
  (let [handler (auth/wrap #(core/handler % false))
        start (handler {:uri "/examples/session" :request-method :get})
        cookie (cookie-from start)
        response (handler {:uri "/examples/session"
                           :request-method :post
                           :headers {"cookie" cookie
                                     "content-type" "application/x-www-form-urlencoded"}
                           :body "_action=signin%21&name=Ada"})]
    (is (= 403 (:status response)))))

(deftest sign-in-sets-user-and-flash
  (let [handler (auth/wrap #(core/handler % false))
        start (handler {:uri "/examples/session" :request-method :get})
        cookie (cookie-from start)
        token (second (re-find #"name=\"_csrf\"[^>]*value=\"([^\"]+)\"" (:body start)))
        signed (handler {:uri "/examples/session"
                         :request-method :post
                         :headers {"cookie" cookie
                                   "content-type" "application/x-www-form-urlencoded"}
                         :body (str "_action=signin%21&name=Ada&_csrf=" token)})
        next-cookie (or (cookie-from signed) cookie)
        page (handler {:uri "/examples/session"
                       :request-method :get
                       :headers {"cookie" next-cookie}})]
    (is (= 303 (:status signed)))
    (is (str/includes? (:body page) "Signed in as Ada"))
    (is (str/includes? (:body page) "Ada"))))
