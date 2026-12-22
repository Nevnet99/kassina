(ns kassina.reload-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [kassina.core :as core]
            [kassina.reload :as reload]))

(deftest snapshot-detects-rewrites
  (let [dir (io/file (System/getProperty "java.io.tmpdir")
                     (str "kassina-reload-" (System/nanoTime)))
        page (io/file dir "index.kass")]
    (try
      (.mkdirs dir)
      (spit page "(view (defn render [_] [:p \"one\"]))")
      (let [before (reload/snapshot dir)]
        (spit page "(view (defn render [_] [:p \"two\"]))")
        (let [after (reload/snapshot dir)
              changed (reload/changed-files before after)]
          (is (= [(.getPath page)] changed))))
      (finally
        (.delete page)
        (.delete dir)))))

(deftest broken-file-reports-load-error
  (let [file (java.io.File/createTempFile "broken" ".kass")]
    (try
      (spit file "(view (defn render [_]")
      (let [err (reload/inspect-changes [(.getPath file)])]
        (is (some? err))
        (is (str/includes? (:file err) ".kass")))
      (finally
        (.delete file)))))

(deftest handler-injects-reload-script
  (let [response (core/handler {:uri "/" :request-method :get} true)]
    (is (= 200 (:status response)))
    (is (str/includes? (:body response) "/__kassina/reload.js"))
    (is (re-find #"nonce=\"[^\"]+\"" (:body response)))))

(deftest handler-can-skip-reload-script
  (let [response (core/handler {:uri "/" :request-method :get} false)]
    (is (= 200 (:status response)))
    (is (not (str/includes? (:body response) "/__kassina/reload.js")))
    (is (str/includes? (:body response) "/__kassina/htmx.min.js"))))

(deftest reload-js-is-served
  (let [response (core/handler {:uri "/__kassina/reload.js" :request-method :get} true)]
    (is (= 200 (:status response)))
    (is (str/includes? (:body response) "EventSource"))))

(deftest diagram-svg-is-served
  (let [response (core/handler {:uri "/docs/diagrams/layout-walk.svg" :request-method :get} true)]
    (is (= 200 (:status response)))
    (is (str/includes? (get-in response [:headers "Content-Type"]) "image/svg+xml"))
    (is (str/includes? (:body response) "walk up"))))
