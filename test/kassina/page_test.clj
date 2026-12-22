(ns kassina.page-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [kassina.page :as page]
            [kassina.router :as router]))

(defn- html [uri]
  (:body (router/render-uri {:uri uri :request-method :get})))

(deftest home-page-renders-html
  (let [html (html "/")]
    (is (str/starts-with? html "<!DOCTYPE html>"))
    (is (str/includes? html "<title>Kassina</title>"))
    (is (str/includes? html "pages/index.kass"))
    (is (str/includes? html "Kassina is a Clojure library for server-rendered websites."))
    (is (str/includes? html "href=\"/start\""))
    (is (str/includes? html "id=\"kassina-style\""))
    (is (str/includes? html "/__kassina/htmx.min.js"))))

(deftest start-route-renders
  (let [html (html "/start")]
    (is (str/includes? html "<title>Getting started · Kassina</title>"))
    (is (str/includes? html "pages/start.kass"))))

(deftest slug-route-reads-path-param
  (let [html (html "/examples/hello")]
    (is (str/includes? html "<title>hello · Kassina</title>"))
    (is (str/includes? html ">hello</h1>"))
    (is (str/includes? html "pages/examples/[slug].kass"))
    (is (str/includes? html "class=\"examples\""))
    (is (str/includes? html "aria-label=\"Examples\""))
    (is (str/includes? html "aria-label=\"Documentation\""))))

(deftest unknown-route-misses
  (is (nil? (router/render-uri {:uri "/missing" :request-method :get}))))

(deftest view-escapes-html
  (let [file (java.io.File/createTempFile "escape" ".kass")]
    (try
      (spit file
            "(view (defn render [_] [:p \"<script>alert(1)</script>\"]))")
      (let [html (page/render-file file {})]
        (is (str/includes? html "&lt;script&gt;alert(1)&lt;/script&gt;"))
        (is (not (str/includes? html "<script>alert(1)</script>"))))
      (finally
        (.delete file)))))

(deftest missing-view-fails
  (let [file (java.io.File/createTempFile "noview" ".kass")]
    (try
      (spit file "(style \"p { color: red; }\")")
      (is (thrown-with-msg? clojure.lang.ExceptionInfo
                            #"needs a \(view\) form"
                            (page/load-kass file)))
      (finally
        (.delete file)))))

(deftest reload-drops-removed-vars
  (let [file (java.io.File/createTempFile "reload-ns" ".kass")]
    (try
      (spit file "(view (defn leftover [] :old) (defn render [_] [:p \"one\"]))")
      (let [first-load (page/load-kass file)]
        (is (some? (get (ns-interns (:ns first-load)) 'leftover)))
        (spit file "(view (defn render [_] [:p \"two\"]))")
        (let [second-load (page/load-kass file)]
          (is (nil? (get (ns-interns (:ns second-load)) 'leftover)))
          (is (str/includes? (page/render-html second-load {}) ">two</p>"))))
      (finally
        (.delete file)))))

(deftest config-is-read-as-data
  (let [file (java.io.File/createTempFile "config" ".kass")]
    (try
      (spit file
            "(config {:cache {:scope :public :ttl 3000}})
             (view (defn render [_] [:p \"ok\"]))")
      (is (= {:cache {:scope :public :ttl 3000}}
             (:config (page/load-kass file))))
      (finally
        (.delete file)))))
