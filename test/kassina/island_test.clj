(ns kassina.island-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [kassina.core :as core]
            [kassina.island :as island]
            [kassina.router :as router]))

(deftest reads-island-name-from-query-or-header
  (is (= "notes-list"
         (island/requested {:params {:_island "notes-list"}})))
  (is (= "notes-list"
         (island/requested {:headers {"kassina-island" "notes-list"}})))
  (is (nil? (island/requested {:params {}}))))

(deftest rejects-reserved-and-action-names
  (is (island/allowed? "notes-list"))
  (is (not (island/allowed? "render")))
  (is (not (island/allowed? "save!")))
  (is (not (island/allowed? "../x"))))

(deftest notes-island-skips-layouts
  (let [full (core/handler {:uri "/examples/note" :request-method :get} false)
        slice (core/handler {:uri "/examples/note"
                             :query-string "_island=notes-list"
                             :request-method :get}
                            false)]
    (is (= 200 (:status full)))
    (is (str/includes? (:body full) "<!DOCTYPE html>"))
    (is (str/includes? (:body full) "aria-label=\"Documentation\""))
    (is (= 200 (:status slice)))
    (is (str/includes? (:body slice) "<!DOCTYPE html>"))
    (is (str/includes? (:body slice) "id=\"kassina-style\""))
    (is (not (str/includes? (:body slice) "aria-label=\"Documentation\"")))
    (is (not (str/includes? (:body slice) "aria-label=\"Examples\"")))
    (is (or (str/includes? (:body slice) "class=\"notes\"")
            (str/includes? (:body slice) "No notes yet.")))
    (is (str/includes? (:body full) "id=\"notes-panel\""))
    (is (str/includes? (:body full) "hx-target=\"#notes-panel\""))))

(deftest header-can-request-the-same-island
  (let [slice (core/handler {:uri "/examples/note"
                             :request-method :get
                             :headers {"kassina-island" "notes-list"}}
                            false)]
    (is (= 200 (:status slice)))
    (is (not (str/includes? (:body slice) "<!DOCTYPE html>")))
    (is (not (str/includes? (:body slice) "aria-label=\"Documentation\"")))))

(deftest unknown-island-is-missing
  (let [response (core/handler {:uri "/examples/note"
                                :query-string "_island=missing"
                                :request-method :get}
                               false)]
    (is (= 404 (:status response)))
    (is (str/includes? (:body response) "No island named missing."))))

(deftest guessed-helper-names-are-not-islands
  (doseq [guess ["read-notes" "notes-file" "figure" "save"]]
    (let [response (core/handler {:uri "/examples/note"
                                  :query-string (str "_island=" guess)
                                  :request-method :get}
                                 false)]
      (is (= 404 (:status response)) guess)
      (is (not (str/includes? (:body response) "Wrong number of args")) guess))))

(deftest failed-post-can-rerender-an-island
  (let [response (router/handle {:uri "/examples/note"
                                 :query-string "_island=notes-list"
                                 :request-method :post
                                 :headers {"content-type" "application/x-www-form-urlencoded"}
                                 :body "_action=save%21&note="})]
    (is (= 422 (:status response)))
    (is (str/includes? (:body response) "<!DOCTYPE html>"))
    (is (not (str/includes? (:body response) "aria-label=\"Documentation\"")))))

(deftest failed-header-post-returns-the-panel-island
  (let [response (core/handler {:uri "/examples/note"
                                :request-method :post
                                :headers {"content-type" "application/x-www-form-urlencoded"
                                          "kassina-island" "notes-panel"}
                                :body "_action=save%21&note="}
                               false)]
    (is (= 422 (:status response)))
    (is (not (str/includes? (:body response) "<!DOCTYPE html>")))
    (is (str/includes? (:body response) "Write a note before saving."))
    (is (str/includes? (:body response) "hx-target=\"#notes-panel\""))
    (is (not (str/includes? (:body response) "aria-label=\"Documentation\"")))))
