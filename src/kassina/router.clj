(ns kassina.router
  "Map the pages/ tree onto URLs."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [kassina.action :as action]
            [kassina.cache :as cache]
            [kassina.island :as island]
            [kassina.page :as page]
            [kassina.request :as request]))

(def default-pages-dir "pages")

(defn- kass-files [dir]
  (let [root (io/file dir)]
    (when (.isDirectory root)
      (->> (file-seq root)
           (filter #(and (.isFile %) (str/ends-with? (.getName %) ".kass")))))))

(defn- relative-parts [dir file]
  (let [root (.toPath (.getCanonicalFile (io/file dir)))
        path (.toPath (.getCanonicalFile file))]
    (mapv str (iterator-seq (.iterator (.relativize root path))))))

(defn- segment [part]
  (if-let [[_ name] (re-matches #"\[([A-Za-z_][A-Za-z0-9_-]*)\]" part)]
    {:param (keyword name)}
    part))

(defn- route-parts [parts]
  (let [parts (if (str/ends-with? (last parts) ".kass")
                (conj (vec (butlast parts))
                      (str/replace (last parts) #"\.kass$" ""))
                parts)
        parts (if (= "index" (last parts))
                (vec (butlast parts))
                parts)]
    (mapv segment parts)))

(defn- layout? [file]
  (= "layout.kass" (.getName file)))

(defn routes
  "Return route maps for every page file under dir."
  ([] (routes default-pages-dir))
  ([dir]
   (->> (kass-files dir)
        (remove layout?)
        (map (fn [file]
               {:file (.getPath file)
                :parts (route-parts (relative-parts dir file))}))
        (sort-by (fn [{:keys [parts]}]
                   [(count (filter map? parts)) (count parts)]))
        vec)))

(defn- uri-parts [uri]
  (->> (str/split (or uri "/") #"/")
       (remove str/blank?)
       vec))

(defn- match-parts [route-parts request-parts]
  (when (= (count route-parts) (count request-parts))
    (reduce
     (fn [params [route-part request-part]]
       (cond
         (map? route-part) (assoc params (:param route-part) request-part)
         (= route-part request-part) params
         :else (reduced nil)))
     {}
     (map vector route-parts request-parts))))

(defn match-route
  "Find the page for a URI. Static segments win over [params]."
  ([uri] (match-route default-pages-dir uri))
  ([dir uri]
   (let [request-parts (uri-parts uri)]
     (some (fn [route]
             (when-let [params (match-parts (:parts route) request-parts)]
               (assoc route :params params)))
           (routes dir)))))

(defn- layout-files [dir page-file]
  (let [root (.getCanonicalFile (io/file dir))
        page (.getCanonicalFile (io/file page-file))]
    (loop [folder (.getParentFile page)
           found []]
      (if (or (nil? folder)
              (not (.startsWith (.toPath folder) (.toPath root))))
        found
        (let [layout (io/file folder "layout.kass")]
          (recur (.getParentFile folder)
                 (if (.isFile layout)
                   (conj found layout)
                   found)))))))

(defn- wrap-layout [layout request body]
  (let [data (assoc (or (page/load-data layout request) {}) :children body)]
    {:body (page/render-view layout data)
     :css (:style layout)
     :title (:title data)}))

(defn- with-route-params [match request]
  (assoc request
         :path-params (:params match)
         :params (merge (:params request) (:params match))))

(defn render-match
  "Render a matched page, wrapped in any layout.kass files above it."
  ([match request] (render-match default-pages-dir match request))
  ([dir match request] (render-match dir match request nil))
  ([dir match request extra]
   (let [request (with-route-params match request)
         page (page/load-kass (:file match))
         page-data (merge (or (page/load-data page request) {}) extra)
         page-body (page/render-view page page-data)
         layouts (map page/load-kass (layout-files dir (:file match)))
         wrapped (reduce (fn [acc layout]
                           (let [next (wrap-layout layout request (:body acc))]
                             {:body (:body next)
                              :css (str (:css next) "\n" (:css acc))
                              :title (or (:title acc) (:title next))}))
                         {:body page-body
                          :css (:style page)
                          :title (:title page-data)}
                         layouts)
         config (apply cache/merge-config
                       (concat (map :config (reverse layouts))
                               [(:config page)]))]
     {:body (page/document (assoc wrapped :nonce (:nonce request)))
      :config config})))

(defn render-uri
  "Render the page for this request URI, or nil if none matches.
  Returns {:body html :config config}."
  ([request] (render-uri default-pages-dir request))
  ([dir request]
   (let [request (request/prepare request)]
     (when-let [match (match-route dir (:uri request))]
       (render-match dir match request)))))

(defn- html-page [title message]
  (str "<!DOCTYPE html>"
       "<html lang=\"en\"><head><meta charset=\"utf-8\" />"
       "<title>" title "</title></head>"
       "<body><p>" message "</p></body></html>"))

(defn- missing-island [name]
  {:status 404
   :body (html-page "Not found" (str "No island named " name "."))
   :config cache/default-config})

(defn render-island-match
  "Render one named island from a matched page. Layouts are skipped."
  ([match request] (render-island-match default-pages-dir match request))
  ([dir match request] (render-island-match dir match request nil))
  ([dir match request extra]
   (let [request (with-route-params match request)
         page (page/load-kass (:file match))
         chosen (island/requested request)]
     (if-not (and (island/declared? page chosen)
                  (page/fn-var page chosen))
       (missing-island chosen)
       (let [data (merge (or (page/load-data page request) {}) extra)
             slice (page/render-island page chosen data)
             layouts (map page/load-kass (layout-files dir (:file match)))
             css (str/join "\n" (concat (map :style (reverse layouts)) [(:style page)]))
             body (if (island/header-request? request)
                    slice
                    (page/document {:title (str chosen " · Kassina")
                                    :css css
                                    :body slice
                                    :nonce (:nonce request)}))]
         (cond-> {:status 200
                  :body body
                  :config (:config page)
                  :island chosen}
           (island/htmx-history-headers request 200)
           (assoc :headers (island/htmx-history-headers request 200))))))))

(defn- post-match [dir match request]
  (let [request (with-route-params match request)
        page (page/load-kass (:file match))]
    (try
      (let [result (action/run page request)]
        (if-let [url (:redirect result)]
          (cond-> {:status 303
                   :redirect url
                   :headers {"Location" url
                             "Cache-Control" "no-store"}
                   :body ""}
            (contains? result :session) (assoc :session (:session result))
            (:flash result) (assoc :flash (:flash result)))
          (let [status (if (or (get-in result [:render :error])
                               (get-in result [:render :errors]))
                         422
                         200)
                rendered (if (island/requested request)
                           (render-island-match dir match request (:render result))
                           (render-match dir match request (:render result)))]
            (cond-> {:status (if (= 404 (:status rendered)) 404 status)
                     :body (:body rendered)
                     :config (:config rendered)}
              (:headers rendered) (assoc :headers (:headers rendered))
              (island/htmx-history-headers request status)
              (update :headers merge (island/htmx-history-headers request status))))))
      (catch clojure.lang.ExceptionInfo err
        (if (= 405 (:status (ex-data err)))
          {:status 405
           :body (html-page "Method not allowed" (.getMessage err))
           :config cache/default-config}
          (throw err))))))

(defn handle
  "Handle a page request. Returns a response map, or nil if no page matches."
  ([request] (handle default-pages-dir request))
  ([dir request]
   (let [request (request/prepare request)
         method (:request-method request)]
     (when-let [match (match-route dir (:uri request))]
       (cond
         (= :get method)
         (if (island/requested request)
           (render-island-match dir match request)
           (let [rendered (render-match dir match request)]
             (cond-> {:status 200
                      :body (:body rendered)
                      :config (:config rendered)}
               (:headers rendered) (assoc :headers (:headers rendered)))))

         (= :post method)
         (post-match dir match request)

         :else
         {:status 405
          :body (html-page "Method not allowed" "This URL accepts GET and POST.")
          :config cache/default-config})))))
