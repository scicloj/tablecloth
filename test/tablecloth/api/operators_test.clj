(ns tablecloth.api.operators-test
  (:refer-clojure :exclude [* + - / < <= > >= abs and bit-and bit-and-not bit-clear bit-flip
                              bit-not bit-or bit-set bit-shift-left bit-shift-right bit-test bit-xor
                              even? identity infinite? max min neg? not odd? odd? or pos? quot rem
                              unsigned-bit-shift-right zero?])
  (:require [tablecloth.api :refer [dataset]]
            [tablecloth.api.lift-operators :as ds-lift]
            [tablecloth.column.api]
            [tablecloth.utils.codegen :as codegen]
            [tech.v3.datatype :refer [elemwise-datatype]]
            [midje.sweet :refer [fact facts => throws]])
  (:use [tablecloth.api.operators]))


(facts
 "about ops that return the op result"

 (facts
  "about ops that take a maximum of one column and return a scalar"
  (let [ds (dataset {:label [:a :b :a :b]
                     :value [1 2 3 4]})]
    (let [ops [kurtosis
               magnitude
               magnitude-squared
               mean
               mean-fast
               median
               quartile-1
               quartile-3
               reduce-*
               reduce-+
               reduce-max
               reduce-min
               skew
               sum
               sum-fast
               variance]]
      (doseq [op ops]
        (fact "ops can aggregate a regular dataset"
              (let [result (op ds [:value])]
                result => tablecloth.api/dataset?
                (contains? result "summary") => true))
        (fact "ops can aggregate a grouped ds"
              (let [result (-> ds
                         (tablecloth.api/group-by :label)
                         (op [:value]))]
                result => tablecloth.api/dataset?
                (contains? result "summary") => true))))))

 (facts
  "about ops that take a maximum of two columns and return a scalar"
  (let [ds (dataset {:label [:a :b :a :b]
                     :values1 [1 2 3 4]
                     :values2 [5 6 7 8]})]
    (let [ops [distance
               distance-squared
               dot-product]]
      (doseq [op ops]
        (fact "ops can aggregate a regular dataset"
              (let [result (op ds [:values1 :values2])]
                result => tablecloth.api/dataset?
                (contains? result "summary")))
        (fact "ops can aggregate a grouped dataset"
              (let [result (-> ds
                               (tablecloth.api/group-by :label)
                               (op [:values1 :values2]))]
                result => tablecloth.api/dataset?
                (contains? result "summary"))))))))

(facts
 "about ops that return a dataset with a new column"

 (facts
  "about ops that take a maximum of one column"
  (let [ds (dataset {:a [1 2 3]})]
    (let [result (shift ds :b [:a] 1)]
      (:b result) => [1 1 2])

    (let [ops [cummax
               cummin
               cumprod
               cumsum
               abs
               acos
               asin
               atan
               bit-not
               cbrt
               ceil
               cos
               cosh
               even?
               exp
               expm1
               finite?
               floor
               get-significand
               identity
               infinite?
               log
               log10
               log1p
               logistic
               mathematical-integer?
               nan?
               neg?
               next-down
               next-up
               normalize
               not
               odd?
               pos?
               rint
               round
               signum
               sin
               sinh
               sq
               sqrt
               tan
               tanh
               to-degrees
               to-radians
               ulp
               zero?]]
        (doseq [op ops]
          (let [result (op ds :b [:a])]
            (contains? result :b) => true)))))

 (facts
  "about ops that take a maximum of two columns"
  (let [ops [and eq not-eq or]
        ds (dataset {:a [1 2 3]
                     :b [4 5 6]})]
      (doseq [op ops]
        (let [result (op ds :c [:a :b :c])]
          (contains? result :c) => true))))

 (facts
  "about ops that take a maximum of three columns"
  (let [ops [< > <= >=]
        ds (dataset {:a [1 2 3]
                     :b [4 5 6]
                     :c [7 8 9]})]
    (doseq [op ops]
      (let [result (op ds :d [:a :b :c])]
        (contains? result :d) => true))))

 (facts
  "about ops that can take an unlimited number of columns"
  (let [ops [/
             -
             +
             *
             atan2
             ;; equals  // this function doesn't seem to handle more than two cols
             hypot
             bit-and
             bit-and-not
             bit-clear
             bit-flip
             bit-or
             bit-set
             bit-shift-right
             bit-shift-left
             bit-xor
             ieee-remainder
             max
             min
             pow
             quot
             rem
             unsigned-bit-shift-right]
        ds (dataset {:a [1 2 3]
                     :b [4 5 6]
                     :c [7 8 9]
                     :d [10 11 12]})]
    (doseq [op ops]
      (let [result (op ds :e [:a :b :c :d])]
        (contains? result :e) => true)))))

(facts
 "about aggregators that take options"
 (let [ds (dataset {:label [:a :a :a :b :b :b]
                    :value [1 nil 3 4 6 9]})
       summary #(first (get % "summary"))]
   (doseq [op [kurtosis mean median quartile-1 quartile-3 skew sum variance]]
     (fact "options reach the column operation"
           (op ds [:value] {:nan-strategy :exception}) => (throws Exception)))
   (doseq [op [kurtosis mean quartile-3 skew sum variance]]
     (fact ":nan-strategy :keep turns a missing value into a missing result"
           (summary (op ds [:value])) => number?
           (summary (op ds [:value] {:nan-strategy :keep})) => nil))
   (fact "options apply to each group"
         (-> ds (tablecloth.api/group-by :label) (sum [:value] {:nan-strategy :keep}) (get "summary") vec)
         => [nil 19.0])))

(facts
 "about percentiles, which returns one value per percentage, not one per row"
 (fact "is not lifted to the Dataset API"
       (contains? (codegen/deserialize-lift-fn-lookup ds-lift/serialized-lift-fn-lookup) 'percentiles) => false
       (ns-resolve 'tablecloth.api.operators 'percentiles) => nil
       (ns-resolve 'tablecloth.api 'percentiles) => nil)
 (fact "stays in the Column API"
       (let [col (tablecloth.column.api/column [1 2 3 4])]
         (vec (tablecloth.column.api/percentiles col [25 75])) => [1.25 3.75]
         (vec (tablecloth.column.api.operators/percentiles col [25 75] {:estimation-type :r7})) => [1.75 3.25])))
