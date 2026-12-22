(ns kassina.cache-test
  (:require [clojure.test :refer [deftest is]]
            [kassina.cache :as cache]
            [kassina.core :as core]
            [kassina.router :as router]))

(deftest docs-layout-sets-public-cache
  (is (= {:scope :public :ttl 60000}
         (get-in (router/render-uri {:uri "/" :request-method :get})
                 [:config :cache])))
  (is (= "public, max-age=60"
         (cache/cache-control {:cache {:scope :public :ttl 60000}})))
  (is (= "no-store"
         (get-in (core/handler {:uri "/" :request-method :get} false)
                 [:headers "Cache-Control"]))))

(deftest reload-keeps-pages-uncached
  (is (= "no-store"
         (get-in (core/handler {:uri "/" :request-method :get} true)
                 [:headers "Cache-Control"]))))

(deftest private-cache-header
  (is (= "private, max-age=3"
         (cache/cache-control {:cache {:scope :private :ttl 3000}})))
  (is (= "no-store"
         (cache/cache-control {:cache {:scope :private :ttl 3000}}
                              {:nonce? true}))))

(deftest set-cookie-forces-no-store
  (is (cache/set-cookie? {:headers {"Set-Cookie" "sid=1"}}))
  (is (not (cache/set-cookie? {:headers {"Cache-Control" "public"}}))))

(deftest islands-config-is-read-as-data
  (is (= ["notes-list"]
         (:islands (cache/parse-config '({:islands ["notes-list"]})
                                       "pages/note.kass")))))

(deftest bad-island-name-fails
  (is (thrown-with-msg? clojure.lang.ExceptionInfo
                        #":islands names must start"
                        (cache/parse-config '({:islands ["save!"]})
                                            "pages/bad.kass"))))

(deftest bad-cache-scope-fails
  (is (thrown-with-msg? clojure.lang.ExceptionInfo
                        #":scope must be"
                        (cache/parse-config '({:cache {:scope :shared :ttl 3000}})
                                            "pages/bad.kass"))))
