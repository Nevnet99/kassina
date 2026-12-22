(ns kassina.page
  "Load a .kass file and turn it into an HTML document."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [hiccup2.core :as h]
            [kassina.cache :as cache])
  (:import [java.io PushbackReader]))

(def ^:private allowed-heads #{'config 'server 'view 'style 'client})

(defn- read-forms [file]
  (with-open [reader (PushbackReader. (io/reader file :encoding "UTF-8"))]
    (loop [forms []]
      (let [form (read {:eof ::eof} reader)]
        (if (= ::eof form)
          forms
          (recur (conj forms form)))))))

(defn- block-map [forms file]
  (reduce
   (fn [acc form]
     (when-not (and (seq? form) (symbol? (first form)))
       (throw (ex-info "A .kass file is a list of (config), (server), (view), (style), and (client) forms."
                       {:file (str file) :form form})))
     (let [head (first form)]
       (when-not (allowed-heads head)
         (throw (ex-info (str "Unknown .kass form: " head)
                         {:file (str file) :form form})))
       (when (contains? acc head)
         (throw (ex-info (str "Duplicate .kass form: " head)
                         {:file (str file)})))
       (assoc acc head (rest form))))
   {}
   forms))

(defn- ns-for [file]
  (let [stem (-> (str file)
                 (str/replace #"\\" "/")
                 (str/replace #"\.kass$" "")
                 (str/replace #"[^A-Za-z0-9]+" "-")
                 (str/replace #"^-+|-+$" ""))]
    (symbol (str "kassina.kass." (if (seq stem) stem "page")))))

(defn- eval-forms! [namespace forms]
  (doseq [form forms]
    (binding [*ns* namespace]
      (eval form))))

(defn- reset-ns!
  "Drop vars from a previous load so a deleted defn cannot linger."
  [namespace]
  (doseq [sym (keys (ns-interns namespace))]
    (ns-unmap namespace sym))
  (doseq [sym (keys (ns-refers namespace))]
    (ns-unmap namespace sym)))

(defn- style-text [forms]
  (->> forms
       (map (fn [form]
              (cond
                (string? form) form
                :else (throw (ex-info "(style) takes CSS strings." {:form form})))))
       (str/join "\n")))

(defn load-kass
  "Read and evaluate a .kass file. Returns {:ns :style :file}."
  [file]
  (let [file (io/file file)
        forms (read-forms file)
        blocks (block-map forms file)
        view-forms (get blocks 'view)]
    (when-not view-forms
      (throw (ex-info "A .kass file needs a (view) form." {:file (str file)})))
    (let [namespace (create-ns (ns-for file))]
      (reset-ns! namespace)
      (binding [*ns* namespace]
        (refer-clojure :exclude '[load])
        (eval-forms! namespace (get blocks 'server))
        (eval-forms! namespace view-forms))
      (when-not (get (ns-interns namespace) 'render)
        (throw (ex-info "(view) must define render." {:file (str file)})))
      {:file (str file)
       :ns namespace
       :style (style-text (get blocks 'style))
       :config (cache/parse-config (get blocks 'config) file)})))

(defn fn-var
  "Return the interned function var named sym, or nil."
  [page sym]
  (get (ns-interns (:ns page)) (symbol sym)))

(defn call
  "Call an interned function on a loaded .kass file, if it exists."
  [page sym & args]
  (when-let [found (fn-var page sym)]
    (apply found args)))

(defn load-data
  "Call load on a loaded .kass file, if it defines one."
  [page request]
  (call page 'load request))

(defn html
  "Turn Hiccup into an HTML string."
  [body]
  (str (h/html body)))

(defn render-view
  "Call render on a loaded .kass file."
  [page data]
  (call page 'render data))

(defn render-island
  "Call a named island function and return an HTML slice."
  [page island data]
  (html (call page island data)))

(defn- nonce-attrs [nonce]
  (cond-> {}
    nonce (assoc :nonce nonce)))

(defn document
  "Wrap a body, title, and CSS in an HTML document."
  [{:keys [title css body nonce]}]
  (str
   "<!DOCTYPE html>"
   (h/html
    [:html {:lang "en"}
     [:head
      [:meta {:charset "utf-8"}]
      [:meta {:name "viewport" :content "width=device-width, initial-scale=1"}]
      [:title (or title "Kassina")]
      (when (seq css)
        [:style (merge {:id "kassina-style"} (nonce-attrs nonce)) (h/raw css)])
      [:script (merge {:src "/__kassina/htmx.min.js" :defer true} (nonce-attrs nonce))]]
     [:body (h/raw (if (string? body) body (html body)))]])))

(defn render-html
  "Render a loaded page to an HTML document string."
  [page request]
  (let [data (or (load-data page request) {})
        body (render-view page data)]
    (document {:title (:title data)
               :css (:style page)
               :body body})))

(defn render-file
  "Load a .kass file and render it for this request."
  [file request]
  (render-html (load-kass file) request))
