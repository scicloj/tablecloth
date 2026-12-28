(ns tablecloth.utils.codegen
  (:import [java.io Writer]
           [java.util.regex Pattern])
  (:require [clojure.java.io :as io]
            [clojure.pprint]
            [tech.v3.datatype.export-symbols :as exporter]))

(defn- writeln!
  ^Writer [^Writer writer strdata & strdatas]
  (.append writer (str strdata))
  (doseq [data strdatas]
    (when data
      (.append writer (str data))))
  (.append writer "\n")
  writer)

(defn- write-empty-ln! ^Writer [^Writer writer]
  (writeln! writer "")
  writer)

(defn- write-pp ^Writer [^Writer writer item]
  (clojure.pprint/pprint item writer)
  writer)

(defn deserialize-lift-fn-lookup [serialized-lift-fn-lookup]
  (reduce (fn [m [symlist liftfn]]
            (loop [syms symlist
                   result m]
              (if (empty? syms)
                result
                (recur (rest syms) (assoc result (first syms) liftfn)))))
          {}
          serialized-lift-fn-lookup))

(defn get-meta
  "The metadata lift fns need from the var named by `fn-sym`."
  [fn-sym]
  (-> fn-sym resolve meta (select-keys [:doc :arglists])))

(defn get-lifted
  "Builds each lifted form, reading var metadata with `get-meta-fn`
  (default `get-meta`). Tests pass their own to supply metadata."
  ([lift-fn-lookup source-ns]
   (get-lifted lift-fn-lookup source-ns get-meta))
  ([lift-fn-lookup source-ns get-meta-fn]
   (map (fn [[fnsym {:keys [lift-fn optional-args]}]]
          (let [fn-sym (symbol (name source-ns) (name fnsym))]
            (lift-fn fn-sym (get-meta-fn fn-sym) optional-args)))
        (deserialize-lift-fn-lookup lift-fn-lookup))))

(defn namespace-to-path [ns-str]
  (-> ns-str
       (name)
       (clojure.string/replace "." "/")
       (clojure.string/replace "-" "_")
       (->> (str "./src/"))
       (str ".clj")))

(defn build-ns-header
  "Generates a namespace header with the specified target-ns and
  source-ns, along with optional additional dependencies and
  exclusions. If exclusions are provided, they will be used to exclude
  the specified symbol(s) from the :refer-clojure directive."
  ([target-ns source-ns]
   (build-ns-header target-ns source-ns nil nil))
  ([target-ns source-ns additional-deps]
   (build-ns-header target-ns source-ns additional-deps nil))
  ([target-ns source-ns additional-deps exclusions]
   (let [ns (symbol "ns")]
     `(~ns ~target-ns
       (:require [~source-ns]
                 ~@(for [dep additional-deps]
                     [dep]))
       ~@(when exclusions `((:refer-clojure :exclude ~exclusions)))))))

(defn do-lift
  "Writes the lifted functions to target namespace.

   Example:
     {:target-ns 'tablecloth.api.operators
     :source-ns 'tablecloth.column.api.operators
     :lift-fn-lookup {['+ '- '*] lift-fn}
     :deps ['tablecloth.api.columns]
     :exclusions
     '[* + -]}"
[{:keys [target-ns source-ns lift-fn-lookup deps exclusions]}]
  (with-open [writer (io/writer (namespace-to-path target-ns) :append false)]
    (write-pp writer (build-ns-header target-ns source-ns deps exclusions))
    (write-empty-ln! writer)
    (doseq [f (get-lifted lift-fn-lookup source-ns)]
      (-> writer
           (write-pp f)
           (write-empty-ln!)))))

(defn deprecation
  "The :deprecated value of `v`, or of the source var it was exported from."
  [v]
  (let [m (meta v)]
    (if (contains? m :deprecated)
      (:deprecated m)
      (when-let [{:keys [src-ns src-sym]} (:export-info m)]
        (deprecation (requiring-resolve (symbol (name src-ns) (name src-sym))))))))

(defn deprecations
  "Maps each deprecated public var name in `ns-sym` to its :deprecated value."
  [ns-sym]
  (into (sorted-map)
        (keep (fn [[sym v]] (when-some [d (deprecation v)] [sym d])))
        (ns-publics ns-sym)))

(defn mark-deprecated
  "Adds `^{:deprecated ...}` to the top-level def of each name in `deprecations`."
  [src deprecations]
  (reduce-kv
   (fn [src sym d]
     (let [m (re-matcher (re-pattern (str "(?m)^\\((def|defn|defmacro) (" (Pattern/quote (name sym)) ")(?=\\s)")) src)]
       (when-not (.find m)
         (throw (ex-info (str "No generated form for deprecated " sym) {:sym sym})))
       (str (subs src 0 (.start m 2)) "^" (pr-str {:deprecated d}) " " (subs src (.start m 2)))))
   src
   deprecations))

(defn write-api!
  "Generate an API file with `tech.v3.datatype.export-symbols/write-api!`, then restore any `:deprecated` metadata that exporter omits."
  [src-ns dst-ns file exclusions]
  (exporter/write-api! src-ns dst-ns file exclusions)
  (spit file (mark-deprecated (slurp file) (deprecations src-ns))))
