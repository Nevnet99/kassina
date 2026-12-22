(ns kassina.reload
  "Dev-only watch of pages/ and a push to open browsers."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [kassina.page :as page]
            [org.httpkit.server :as http]))

(defonce ^:private clients (atom #{}))
(defonce ^:private watcher (atom nil))

(declare stop!)

(defn kass-files [dir]
  (let [root (io/file dir)]
    (when (.isDirectory root)
      (->> (file-seq root)
           (filter #(and (.isFile %) (str/ends-with? (.getName %) ".kass")))))))

(defn- file-stamp [file]
  [(.lastModified file) (.length file) (hash (slurp file))])

(defn snapshot
  "Map of .kass path to a stamp of mtime, size, and content."
  [dir]
  (into {}
        (map (fn [file]
               [(.getPath file) (file-stamp file)]))
        (kass-files dir)))

(defn changed-files
  "Paths that were added, removed, or rewritten between two snapshots."
  [before after]
  (let [paths (into (set (keys before)) (keys after))]
    (->> paths
         (filter (fn [path]
                   (not= (get before path) (get after path))))
         sort
         vec)))

(defn- json-escape [value]
  (-> (str value)
      (str/replace "\\" "\\\\")
      (str/replace "\"" "\\\"")
      (str/replace "\n" "\\n")
      (str/replace "\r" "\\r")))

(defn- event [name payload]
  (str "event: " name "\n"
       "data: " payload "\n\n"))

(defn- send-event! [ch name payload]
  (http/send! ch (event name payload) false))

(defn broadcast!
  "Send a named SSE event to every open reload client."
  [name payload]
  (doseq [ch @clients]
    (when-not (send-event! ch name payload)
      (swap! clients disj ch))))

(defn- load-error [file]
  (try
    (page/load-kass file)
    nil
    (catch Exception e
      {:file file
       :message (or (.getMessage e) (str (class e)))})))

(defn inspect-changes
  "Load changed files. Returns an error map, or nil if they load."
  [paths]
  (some (fn [path]
          (when (.isFile (io/file path))
            (load-error path)))
        paths))

(defn notify-changes!
  "Tell browsers to patch, or to keep the last good page and show the error."
  [paths]
  (if-let [{:keys [file message]} (inspect-changes paths)]
    (broadcast! "kass-error"
                (str "{\"file\":\"" (json-escape file)
                     "\",\"message\":\"" (json-escape message) "\"}"))
    (broadcast! "reload" "{\"type\":\"reload\"}")))

(defn sse-handler [request]
  (http/as-channel
   request
   {:on-open (fn [ch]
               (swap! clients conj ch)
               (http/send! ch
                           {:status 200
                            :headers {"Content-Type" "text/event-stream"
                                      "Cache-Control" "no-cache, no-store"
                                      "Connection" "keep-alive"}
                            :body ": connected\n\n"}
                           false))
    :on-close (fn [ch _]
                (swap! clients disj ch))}))

(defn start!
  "Poll dir for .kass changes and broadcast reload events. Dev only."
  ([] (start! "pages"))
  ([dir]
   (stop!)
   (let [running (atom true)
         last (atom (snapshot dir))
         thread (Thread.
                 (fn []
                   (while @running
                     (try
                       (Thread/sleep 200)
                     (let [before @last
                           now (snapshot dir)]
                       (when (seq (changed-files before now))
                         (Thread/sleep 80)
                         (let [stable (snapshot dir)]
                           (reset! last stable)
                           (notify-changes! (changed-files before stable)))))
                       (catch InterruptedException _
                         (reset! running false))
                       (catch Exception e
                         (println "Kassina reload watch failed:" (.getMessage e)))))))]
     (.setDaemon thread true)
     (.setName thread "kassina-reload")
     (.start thread)
     (reset! watcher {:running running :thread thread})
     thread)))

(defn stop! []
  (when-let [{:keys [running thread]} @watcher]
    (reset! running false)
    (when thread
      (.interrupt thread))
    (reset! watcher nil)))
