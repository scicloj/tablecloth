(ns tablecloth.codegen-test
  (:require [tablecloth.utils.codegen :as codegen]
            [tablecloth.column.api.lift-operators :as column-lift]
            [tablecloth.api.lift-operators :as ds-lift]
            [tablecloth.api]
            [midje.sweet :refer [fact facts => throws]]))

(defn- arities [defn-form] (drop 3 defn-form))

(defn- contains-form? [form x]
  (boolean (some #{x} (tree-seq coll? seq form))))

(facts "deserialize-lift-fn-lookup maps every symbol to its group's config"
  (codegen/deserialize-lift-fn-lookup {'[a b] {:optional-args {:o 1}} '[c] {:optional-args {:o 2}}})
  => {'a {:optional-args {:o 1}} 'b {:optional-args {:o 1}} 'c {:optional-args {:o 2}}})

(fact "get-lifted qualifies each symbol, passes its metadata and optional args"
  (codegen/get-lifted {'[f] {:lift-fn vector :optional-args {:o 1}}}
                      'src.ns
                      {'src.ns/f {:doc "d" :arglists '([x])}})
  => [['src.ns/f {:doc "d" :arglists '([x])} {:o 1}]])

(fact "get-meta reads doc and arglists from a real var"
  (codegen/get-meta 'clojure.core/inc)
  => {:doc (:doc (meta #'inc)) :arglists '([x])})

(facts "build-ns-header"
  (codegen/build-ns-header 't.ns 's.ns '[d1 d2] '[+ -])
  => '(ns t.ns (:require [s.ns] [d1] [d2]) (:refer-clojure :exclude [+ -]))
  (codegen/build-ns-header 't.ns 's.ns)
  => '(ns t.ns (:require [s.ns])))

(facts "column operation"
  (let [form (column-lift/lift-op 'src.ns/f {:doc "Doc." :arglists '([x] [x y & more])})]
    (fact "keeps the name, docstring and arglists"
      (take 3 form) => '(defn f "Doc.")
      (map first (arities form)) => '([x] [x y & more]))
    (fact "passes arguments in order and spreads the rest argument"
      (contains-form? form '(src.ns/f x)) => true
      (contains-form? form '(clojure.core/apply src.ns/f x y more)) => true)
    (fact "wraps the result as a Tablecloth column"
      (contains-form? form 'tablecloth.column.internal/return-scalar-or-column) => true))
  (fact "an undocumented var gets an empty docstring"
    (nth (column-lift/lift-op 'src.ns/g {:arglists '([x])}) 2) => ""))

(facts "Dataset operation"
  (let [fn-meta {:arglists '([x y] [x y & args])}
        returns-ds (ds-lift/lift-op 'src.ns/+ fn-meta {:return-ds? true})
        returns-value (ds-lift/lift-op 'src.ns/+ fn-meta {})]
    (fact ":return-ds? puts the target column between the dataset and the selector"
      (map first (arities returns-ds)) => '([ds target-col columns-selector])
      (contains-form? returns-ds 'tablecloth.api.columns/add-or-replace-column) => true)
    (fact "without :return-ds? the result is returned as is"
      (map first (arities returns-value)) => '([ds columns-selector])
      (contains-form? returns-value 'tablecloth.api.columns/add-or-replace-column) => false)
    (fact "an operator taking any number of columns has no column limit"
      (contains-form? returns-ds ##Inf) => true)))

(facts "aggregator"
  (let [form (ds-lift/lift-op 'src.ns/mean {:arglists '([x] [x options])} {:make-aggregator? true})]
    (fact "builds an aggregate call over the selected columns"
      (contains-form? form 'tablecloth.api.aggregate/aggregate) => true
      (contains-form? form 'tablecloth.api.columns/add-or-replace-column) => false)
    (fact "keeps the extra arguments after the dataset and selector"
      (set (map first (arities form))) => #{'[ds columns-selector] '[ds columns-selector options]})
    (fact "passes the extra arguments to the operation"
      (contains-form? form '(clojure.core/conj (clojure.core/apply clojure.core/vector selected-cols) options)) => true)
    (fact "documents the column limit"
      (nth form 2) => #"maximum of 1 columns")))

(fact "the shipped configuration keeps its options"
  (get-in (codegen/deserialize-lift-fn-lookup column-lift/serialized-lift-fn-lookup) ['+ :optional-args]) => nil
  (get-in (codegen/deserialize-lift-fn-lookup ds-lift/serialized-lift-fn-lookup) ['mean :optional-args])
  => {:make-aggregator? true}
  (get-in (codegen/deserialize-lift-fn-lookup ds-lift/serialized-lift-fn-lookup) ['+ :optional-args])
  => {:return-ds? true})

(def ^{:deprecated "Use `inc` instead."} old-inc inc)

(facts "deprecation"
  (fact "reads a var's own :deprecated"
    (codegen/deprecation #'old-inc) => "Use `inc` instead.")
  (fact "follows an exported var to its source"
    (codegen/deprecation (with-meta 'x {:export-info {:src-ns 'tablecloth.codegen-test :src-sym 'old-inc}}))
    => "Use `inc` instead."
    (codegen/deprecation #'tablecloth.api.api-template/write-nippy!) => true)
  (fact "nil when not deprecated"
    (codegen/deprecation #'inc) => nil))

(facts "mark-deprecated"
  (let [src "(defn f\n  ([x]\n  (a/f x)))\n\n\n(defn f2\n  ([x]\n  (a/f2 x)))\n\n\n(def g a/g)\n"]
    (fact "adds metadata to the named defn and def, leaving the rest untouched"
      (codegen/mark-deprecated src {'f true 'g "Use `h`."})
      => "(defn ^{:deprecated true} f\n  ([x]\n  (a/f x)))\n\n\n(defn f2\n  ([x]\n  (a/f2 x)))\n\n\n(def ^{:deprecated \"Use `h`.\"} g a/g)\n")
    (fact "no deprecations, no change"
      (codegen/mark-deprecated src {}) => src)
    (fact "a deprecated name with no form fails loudly"
      (codegen/mark-deprecated src {'missing true}) => (throws clojure.lang.ExceptionInfo))))

(fact "the generated tablecloth.api keeps every deprecated source var deprecated"
  (into {} (for [v [#'tablecloth.api/add-or-replace-column #'tablecloth.api/add-or-replace-columns
                    #'tablecloth.api/write-csv! #'tablecloth.api/write-nippy! #'tablecloth.api/read-nippy]]
             [(:name (meta v)) (:deprecated (meta v))]))
  => {'add-or-replace-column "Use `add-column` instead."
      'add-or-replace-columns "Use `add-columns` instead."
      'write-csv! "Use `write!` instead."
      'write-nippy! true
      'read-nippy true})
