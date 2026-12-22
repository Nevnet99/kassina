(ns kassina.cache
  "Turn page config into Cache-Control headers."
  (:require [clojure.string]))

(def default-config
  {:cache {:scope :none}})

(def ^:private allowed-keys #{:cache :islands})
(def ^:private island-name #"[A-Za-z][A-Za-z0-9-]*")
(def ^:private allowed-scopes #{:public :private :none})
(def ^:private allowed-cache-keys #{:scope :ttl})

(defn- fail [file message data]
  (throw (ex-info message (assoc data :file (str file)))))

(defn parse-config
  "Read a (config) form body. Config is data, not evaluated code."
  [forms file]
  (when (seq forms)
    (when-not (= 1 (count forms))
      (fail file "(config) takes one map." {:forms forms}))
    (let [config (first forms)]
      (when-not (map? config)
        (fail file "(config) takes one map." {:form config}))
      (doseq [key (keys config)]
        (when-not (allowed-keys key)
          (fail file (str "Unknown config key: " key) {:key key})))
      (when-let [cache (:cache config)]
        (when-not (map? cache)
          (fail file ":cache takes a map with :scope and :ttl." {:cache cache}))
        (doseq [key (keys cache)]
          (when-not (allowed-cache-keys key)
            (fail file (str "Unknown cache key: " key) {:key key})))
        (let [scope (:scope cache)
              ttl (:ttl cache)]
          (when-not (allowed-scopes scope)
            (fail file ":cache :scope must be :public, :private, or :none."
                  {:scope scope}))
          (when (#{:public :private} scope)
            (when-not (and (integer? ttl) (pos? ttl))
              (fail file ":cache :ttl must be a positive number of milliseconds."
                    {:ttl ttl})))
          (when (and (= :none scope) (some? ttl) (not (and (integer? ttl) (>= ttl 0))))
            (fail file ":cache :ttl must be a number of milliseconds."
                  {:ttl ttl}))))
      (when-let [islands (:islands config)]
        (when-not (and (vector? islands) (every? string? islands))
          (fail file ":islands takes a vector of names." {:islands islands}))
        (doseq [island islands]
          (when-not (re-matches island-name island)
            (fail file ":islands names must start with a letter and use letters, digits, or hyphens."
                  {:island island}))
          (when (#{"load" "render" "action"} island)
            (fail file (str ":islands cannot include " island ".")
                  {:island island}))))
      config)))

(defn merge-config
  "Later maps win. A page overrides its layouts."
  [& configs]
  (apply merge default-config (remove nil? configs)))

(defn- max-age-seconds [ttl]
  (max 1 (long (Math/ceil (/ ttl 1000.0)))))

(defn set-cookie?
  "True when a response sets a cookie and must not enter a shared cache."
  [response]
  (boolean
   (some (fn [[key _]]
           (= "set-cookie" (clojure.string/lower-case (str key))))
         (:headers response))))

(defn cache-control
  "Return a Cache-Control value. Dev reload and nonce HTML stay uncached."
  ([config] (cache-control config {}))
  ([config {:keys [reload? nonce?]}]
   (let [{:keys [scope ttl]} (:cache (merge-config config))]
     (cond
       reload? "no-store"
       nonce? "no-store"
       (= :public scope) (str "public, max-age=" (max-age-seconds ttl))
       (= :private scope) (str "private, max-age=" (max-age-seconds ttl))
       :else "no-store"))))
