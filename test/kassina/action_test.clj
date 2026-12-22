(ns kassina.action-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [kassina.core :as core]
            [kassina.request :as request]
            [kassina.router :as router])
  (:import [java.io ByteArrayInputStream]
           [java.nio.charset StandardCharsets]))

(defn- temp-pages [files]
  (let [dir (io/file (System/getProperty "java.io.tmpdir")
                     (str "kassina-actions-" (System/nanoTime)))]
    (.mkdirs dir)
    (doseq [[name content] files]
      (spit (io/file dir name) content))
    dir))

(defn- delete-tree [dir]
  (doseq [file (reverse (file-seq dir))]
    (.delete file)))

(def note-page
  "(server
     (defn note-file []
       (java.io.File. (str (System/getProperty \"java.io.tmpdir\")
                           \"/kassina-action-test-note.txt\")))
     (defn load [_]
       (let [file (note-file)]
         {:title \"Note\"
          :note (if (.isFile file) (slurp file) \"\")}))
     (defn save! [request]
       (let [text (get-in request [:params :note])]
         (if (clojure.string/blank? text)
           {:error \"Write a note before saving.\"
            :note text}
           (do (spit (note-file) text)
               {:redirect \"/note\"})))))
   (view
     (defn render [{:keys [note error]}]
       [:main
        (when error [:p.error error])
        [:p.saved note]
        [:form {:method \"post\"}
         [:input {:type \"hidden\" :name \"_action\" :value \"save!\"}]
         [:input {:name \"note\" :value note}]
         [:button \"Save\"]]]))")

(deftest parse-urlencoded-reads-form-fields
  (is (= {:note "hello there" :_action "save!"}
         (request/parse-urlencoded "note=hello+there&_action=save%21"))))

(deftest prepare-reads-query-and-form
  (let [body (ByteArrayInputStream. (.getBytes "note=from-form" StandardCharsets/UTF_8))
        prepared (request/prepare {:request-method :post
                                   :query-string "from=query"
                                   :headers {"content-type" "application/x-www-form-urlencoded"}
                                   :body body})]
    (is (= "query" (get-in prepared [:params :from])))
    (is (= "from-form" (get-in prepared [:params :note])))
    (is (= "from-form" (get-in prepared [:form-params :note])))))

(deftest post-redirects-and-get-shows-the-write
  (let [dir (temp-pages {"note.kass" note-page})
        note-file (io/file (System/getProperty "java.io.tmpdir")
                           "kassina-action-test-note.txt")]
    (try
      (spit note-file "")
      (let [posted (router/handle dir {:uri "/note"
                                       :request-method :post
                                       :headers {"content-type" "application/x-www-form-urlencoded"}
                                       :body "_action=save%21&note=saved+note"})]
        (is (= 303 (:status posted)))
        (is (= "/note" (:redirect posted)))
        (is (= "saved note" (slurp note-file)))
        (let [got (router/handle dir {:uri "/note" :request-method :get})]
          (is (= 200 (:status got)))
          (is (str/includes? (:body got) ">saved note</p>"))))
      (finally
        (.delete note-file)
        (delete-tree dir)))))

(deftest failed-post-rerenders-with-error
  (let [dir (temp-pages {"note.kass" note-page})
        note-file (io/file (System/getProperty "java.io.tmpdir")
                           "kassina-action-test-note.txt")]
    (try
      (spit note-file "kept")
      (let [posted (router/handle dir {:uri "/note"
                                       :request-method :post
                                       :headers {"content-type" "application/x-www-form-urlencoded"}
                                       :body "_action=save%21&note="})]
        (is (= 422 (:status posted)))
        (is (str/includes? (:body posted) "Write a note before saving."))
        (is (= "kept" (slurp note-file))))
      (finally
        (.delete note-file)
        (delete-tree dir)))))

(deftest post-without-action-is-rejected
  (let [response (core/handler {:uri "/start" :request-method :post} false)]
    (is (= 405 (:status response)))
    (is (str/includes? (:body response) "no POST action"))))

(deftest unknown-action-is-rejected
  (let [dir (temp-pages {"note.kass" note-page})]
    (try
      (let [posted (router/handle dir {:uri "/note"
                                       :request-method :post
                                       :headers {"content-type" "application/x-www-form-urlencoded"}
                                       :body "_action=load&note=nope"})]
        (is (= 405 (:status posted))))
      (finally
        (delete-tree dir)))))

(deftest unsafe-redirect-fails
  (let [dir (temp-pages {"go.kass"
                         "(server (defn action [_] \"https://example.com\"))
                          (view (defn render [_] [:p \"go\"]))"})]
    (try
      (is (thrown-with-msg? clojure.lang.ExceptionInfo
                            #"Redirect must be a path"
                            (router/handle dir {:uri "/go" :request-method :post})))
      (finally
        (delete-tree dir)))))

(deftest get-still-renders-docs-home
  (let [response (core/handler {:uri "/" :request-method :get} false)]
    (is (= 200 (:status response)))
    (is (str/includes? (:body response) "Kassina is a Clojure library"))))

(deftest notes-example-keeps-each-save-and-toasts
  (let [notes-file (io/file (System/getProperty "java.io.tmpdir")
                            "kassina-example-notes.edn")
        previous (when (.isFile notes-file) (slurp notes-file))]
    (try
      (spit notes-file "[]")
      (let [first-save (core/handler {:uri "/examples/note"
                                      :request-method :post
                                      :headers {"content-type" "application/x-www-form-urlencoded"}
                                      :body "_action=save%21&note=first+note"}
                                     false)
            second-save (core/handler {:uri "/examples/note"
                                       :request-method :post
                                       :headers {"content-type" "application/x-www-form-urlencoded"}
                                       :body "_action=save%21&note=second+note"}
                                      false)
            listed (core/handler {:uri "/examples/note" :request-method :get} false)
            toasted (core/handler {:uri "/examples/note"
                                   :query-string "saved=1"
                                   :request-method :get}
                                  false)]
        (is (= 303 (:status first-save)))
        (is (= "/examples/note?saved=1" (get-in first-save [:headers "Location"])))
        (is (= 303 (:status second-save)))
        (is (str/includes? (:body listed) "first note"))
        (is (str/includes? (:body listed) "second note"))
        (is (not (str/includes? (:body listed) "Note saved")))
        (is (str/includes? (:body toasted) "Note saved"))
        (is (str/includes? (:body toasted) "role=\"status\""))
        (let [failed (core/handler {:uri "/examples/note"
                                    :query-string "saved=1"
                                    :request-method :post
                                    :headers {"content-type" "application/x-www-form-urlencoded"}
                                    :body "_action=save%21&note="}
                                   false)]
          (is (= 422 (:status failed)))
          (is (str/includes? (:body failed) "Write a note before saving."))
          (is (not (str/includes? (:body failed) "Note saved")))))
      (finally
        (if previous
          (spit notes-file previous)
          (.delete notes-file))))))
