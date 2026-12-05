(ns tablecloth.runtime-isolation-test
  (:require [clojure.java.io :as io]
            [clojure.java.shell :refer [sh]]
            [clojure.string :as str]
            [midje.sweet :refer [fact =>]]))

(def generator-namespaces
  '[tablecloth.utils.codegen
    tablecloth.column.api.lift-operators
    tablecloth.api.lift-operators])

(defn- ns->resource [ns-sym]
  (-> (name ns-sym) (str/replace "-" "_") (str/replace "." "/") (str ".clj")))

(defn- eval-in-fresh-jvm
  "Evaluates `form` in a new JVM on `classpath`; returns the last line it printed, read."
  [classpath form]
  (let [java (str (io/file (System/getProperty "java.home") "bin" "java"))
        {:keys [exit out err]} (sh java "-cp" classpath "clojure.main" "-e" (pr-str form))]
    (if (zero? exit)
      (read-string (last (str/split-lines out)))
      {:exit exit :err err})))

(defn- generator-namespaces-loaded-in-fresh-jvm
  "Requires both operator namespaces in a new JVM on this classpath; returns the
  generator namespaces that got loaded along with them."
  []
  (eval-in-fresh-jvm (System/getProperty "java.class.path")
                     `(do (require 'tablecloth.column.api.operators 'tablecloth.api.operators)
                          (prn (filterv find-ns '~generator-namespaces))
                          (shutdown-agents))))

(defn- classpath-without-dev []
  (let [dev (.getCanonicalFile (io/file "dev"))]
    (->> (str/split (System/getProperty "java.class.path") (re-pattern java.io.File/pathSeparator))
         (remove #(= dev (.getCanonicalFile (io/file %))))
         (str/join java.io.File/pathSeparator))))

(defn- loadable-generator-namespaces-without-dev
  "Generator namespaces a new JVM can require once `dev` is off the classpath."
  []
  (eval-in-fresh-jvm (classpath-without-dev)
                     `(do (prn (filterv #(try (require %) true
                                              (catch java.io.FileNotFoundException _# false))
                                        '~generator-namespaces))
                          (shutdown-agents))))

(fact "the generator namespaces this test watches still exist"
      (remove #(io/resource (ns->resource %)) generator-namespaces) => [])

(fact "loading the generated operators does not load the code generator"
      (generator-namespaces-loaded-in-fresh-jvm) => [])

(fact "the generator namespaces load only from dev"
      (loadable-generator-namespaces-without-dev) => [])
