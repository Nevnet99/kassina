(ns kassina.client-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [kassina.core :as core]
            [kassina.island :as island]))

(deftest htmx-is-served
  (let [response (core/handler {:uri "/__kassina/htmx.min.js" :request-method :get} false)]
    (is (= 200 (:status response)))
    (is (str/includes? (get-in response [:headers "Content-Type"]) "text/javascript"))
    (is (str/includes? (:body response) "4.0.2"))))

(deftest reads-island-name-from-htmx-target
  (is (= "notes-panel"
         (island/requested {:headers {"hx-request" "true"
                                      "hx-target" "div#notes-panel"}})))
  (is (nil? (island/requested {:headers {"hx-request" "true"
                                         "hx-target" "body"}})))
  (is (nil? (island/requested {:headers {"hx-request" "true"
                                         "hx-history-restore-request" "true"
                                         "hx-target" "div#notes-panel"}}))))

(deftest full-page-includes-htmx
  (let [response (core/handler {:uri "/examples/note" :request-method :get} false)]
    (is (= 200 (:status response)))
    (is (str/includes? (:body response) "/__kassina/htmx.min.js"))
    (is (str/includes? (:body response) "id=\"notes-panel\""))
    (is (str/includes? (:body response) "hx-target=\"#notes-panel\""))
    (is (str/includes? (:body response) "hx-history-elt"))
    (is (str/includes? (:body response) "autofocus"))
    (is (= "HX-Request, HX-Target, HX-History-Restore-Request, Kassina-Island"
           (get-in response [:headers "Vary"])))))

(deftest htmx-get-returns-the-bare-island
  (let [response (core/handler {:uri "/examples/note"
                                :request-method :get
                                :headers {"hx-request" "true"
                                          "hx-target" "div#notes-panel"
                                          "hx-request-type" "partial"}}
                               false)]
    (is (= 200 (:status response)))
    (is (not (str/includes? (:body response) "<!DOCTYPE html>")))
    (is (not (str/includes? (:body response) "/__kassina/htmx.min.js")))
    (is (str/includes? (:body response) "Save note"))
    (is (str/includes? (:body response) "autofocus"))
    (is (= "/examples/note" (get-in response [:headers "HX-Push-Url"])))
    (is (not (str/includes? (:body response) "aria-label=\"Documentation\"")))))

(deftest successful-htmx-post-still-redirects
  (let [notes-file (java.io.File. (str (System/getProperty "java.io.tmpdir")
                                       "/kassina-example-notes.edn"))
        previous (when (.isFile notes-file) (slurp notes-file))]
    (try
      (spit notes-file "[]")
      (let [posted (core/handler {:uri "/examples/note"
                                  :request-method :post
                                  :headers {"content-type" "application/x-www-form-urlencoded"
                                            "hx-request" "true"
                                            "hx-target" "div#notes-panel"}
                                  :body "_action=save%21&note=from+htmx"}
                                 false)]
        (is (= 303 (:status posted)))
        (is (= "/examples/note?saved=1" (get-in posted [:headers "Location"])))
        (let [panel (core/handler {:uri "/examples/note"
                                   :query-string "saved=1"
                                   :request-method :get
                                   :headers {"hx-request" "true"
                                             "hx-target" "div#notes-panel"}}
                                  false)]
          (is (= 200 (:status panel)))
          (is (str/includes? (:body panel) "from htmx"))
          (is (str/includes? (:body panel) "Note saved"))
          (is (= "/examples/note?saved=1" (get-in panel [:headers "HX-Push-Url"])))))
      (finally
        (if previous
          (spit notes-file previous)
          (.delete notes-file))))))

(deftest failed-htmx-post-returns-the-panel-island
  (let [response (core/handler {:uri "/examples/note"
                                :request-method :post
                                :headers {"content-type" "application/x-www-form-urlencoded"
                                          "hx-request" "true"
                                          "hx-target" "div#notes-panel"}
                                :body "_action=save%21&note="}
                               false)]
    (is (= 422 (:status response)))
    (is (not (str/includes? (:body response) "<!DOCTYPE html>")))
    (is (str/includes? (:body response) "Write a note before saving."))
    (is (str/includes? (:body response) "hx-target=\"#notes-panel\""))
    (is (= "false" (get-in response [:headers "HX-Push-Url"])))))

(deftest history-restore-returns-the-full-page
  (let [response (core/handler {:uri "/examples/note"
                                :request-method :get
                                :headers {"hx-request" "true"
                                          "hx-history-restore-request" "true"
                                          "hx-target" "div#notes-panel"}}
                               false)]
    (is (= 200 (:status response)))
    (is (str/includes? (:body response) "<!DOCTYPE html>"))
    (is (str/includes? (:body response) "aria-label=\"Documentation\""))
    (is (str/includes? (:body response) "hx-history-elt"))
    (is (nil? (get-in response [:headers "HX-Push-Url"])))))
