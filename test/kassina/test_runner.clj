(ns kassina.test-runner
  (:require [clojure.test :as test]
            [kassina.page-test]
            [kassina.reload-test]
            [kassina.cache-test]
            [kassina.action-test]
            [kassina.auth-test]
            [kassina.island-test]
            [kassina.client-test]
            [kassina.csp-test]))

(defn -main [& _]
  (let [{:keys [fail error]} (test/run-tests 'kassina.page-test
                                            'kassina.reload-test
                                            'kassina.cache-test
                                            'kassina.action-test
                                            'kassina.auth-test
                                            'kassina.island-test
                                            'kassina.client-test
                                            'kassina.csp-test)]
    (System/exit (if (zero? (+ fail error)) 0 1))))
