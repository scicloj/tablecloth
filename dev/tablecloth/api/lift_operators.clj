(ns tablecloth.api.lift-operators
  (:require [tablecloth.api.dataset :refer [columns]]
            [tablecloth.api.columns :refer [select-columns add-or-replace-column]]
            [tablecloth.api.utils :refer [column-names]]
            [tablecloth.api.aggregate :refer [aggregate]]
            [tablecloth.utils.codegen :refer [do-lift]]))

(defn max-cols-allowed [arglists]
  (let [col-symbol-set #{'x 'y 'z}
        longest-arglist (reduce
                         #(if (> (count %1) (count %2)) %1 %2) arglists)]
     (if (= longest-arglist '[x y & args])
      Double/POSITIVE_INFINITY
      (count
       (clojure.set/intersection
        col-symbol-set
        (set longest-arglist))))))

(defn convert-arglists [arglists target-column?]
  (let [convert-arglist
        (fn [arglist]
          (apply conj
                 (if target-column?
                   '[ds target-col columns-selector]
                   '[ds columns-selector])
                 (apply vector (clojure.set/difference (set arglist) #{'x 'y 'z '& 'args}))))]
    (->> arglists (map convert-arglist) set (apply list))))

(defn build-docstring [fn-sym arglists]
  (let [max-allowed (max-cols-allowed arglists)]

    (format 
     "Applies the operation %s to the columns selected by
      `columns-selector` and returns a new ds with the the result in
      `target-col`. %s
      
      `columns-selector can be:
      - name
      - sequence of names
      - map of names with new names (rename)
      - function which filter names (via column metadata)"
     fn-sym
     (when (< max-allowed Double/POSITIVE_INFINITY)
       (format
        "This operation takes a maximum of %s columns, so
         `columns-selector` can yield no more than that many columns."
        max-allowed)))))

(defn lift-op
  "Takes a function symbol `fn-sym` and generates a function that
    applies that function to one or more columns of a dataset, placing
    the result in the target column.

    Resulting signature:
    (lift-op [fn-sym fn-meta opts]) => (fn [ds columns-selector target-col] ...)

    With `:scalar-arity?`, also adds (fn [ds target-col columns-selector scalar] ...),
    which applies `fn-sym` to one selected column and `scalar`, in that order."
  [fn-sym {:keys [arglists]} {:keys [return-ds? make-aggregator? scalar-arity?]
                              :or {return-ds? false
                                   make-aggregator? false
                                   scalar-arity? false}}]
  (let [defn (symbol "defn")
        let (symbol "let")
        max-cols (max-cols-allowed arglists)
        lifted-arglists (convert-arglists arglists return-ds?)
        new-fn-sym (symbol (name fn-sym))
        new-docstring (cond-> (build-docstring fn-sym arglists)
                        scalar-arity? (str "\n\n      With a trailing numeric `scalar`, `columns-selector` must yield
      exactly one column; the result is (" fn-sym " column scalar)."))]
    `(~defn ~new-fn-sym
      ~new-docstring
      ~@(for [args lifted-arglists]
          (if make-aggregator?
            ;; build an aggregator fn
            `(~args
              (~let [~'aggregator
                     (fn [~'agg-ds]
                       (~let [~'ds-with-selected-cols
                              (select-columns ~'agg-ds ~'columns-selector)
                              ~'cols-count
                              (-> ~'ds-with-selected-cols
                                  column-names
                                  count)
                              ~'selected-cols (columns ~'ds-with-selected-cols)]
                        (if (>= ~max-cols ~'cols-count)
                          (apply ~fn-sym ~(clojure.core/let [cols `(apply vector ~'selected-cols)]
                                            (if-let [extra-args (seq (drop 2 args))]
                                              `(conj ~cols ~@extra-args)
                                              cols)))
                          (throw (Exception. (str "Exceeded maximum number of columns allowed for operation."))))))]
               (aggregate ~'ds ~'aggregator)))
            ;; build either a fn that returns a dataset or the result of the operation
            `(~args
              (~let [~'selected-cols (apply vector (columns
                                                   (select-columns ~'ds ~'columns-selector)))
                     ~'args-to-pass (concat ~'selected-cols [~@(drop 3 args)])]
               (if (>= ~max-cols (count ~'selected-cols))
                 (->> ~'args-to-pass
                      (apply ~fn-sym)
                      ~(if return-ds? `(add-or-replace-column ~'ds ~'target-col) `(identity)))
                 (throw (Exception. (str "Exceeded maximum number of columns allowed for operation."))))))))
      ~@(when scalar-arity?
          [`([~'ds ~'target-col ~'columns-selector ~'scalar]
             (when-not (number? ~'scalar)
               (throw (IllegalArgumentException. (str "Expected a numeric scalar, got: " (pr-str ~'scalar)))))
             (~let [~'selected-cols (columns (select-columns ~'ds ~'columns-selector))]
              (if (= 1 (count ~'selected-cols))
                (add-or-replace-column ~'ds ~'target-col (~fn-sym (first ~'selected-cols) ~'scalar))
                (throw (Exception. (str "A scalar operand requires exactly one selected column, got "
                                        (count ~'selected-cols)))))))]))))

(def serialized-lift-fn-lookup
  {'[distance
     distance-squared
     dot-product
     kurtosis
     magnitude
     magnitude-squared
     mean
     mean-fast
     median
     quartile-1
     quartile-3
     #_quartiles ;; this returns a vector of quartiles not sure it fits here
     reduce-*
     reduce-+
     reduce-max
     reduce-min
     skew
     sum
     sum-fast
     variance]
    {:lift-fn lift-op :optional-args {:make-aggregator? true}}
   '[* + - /] {:lift-fn lift-op :optional-args {:return-ds? true :scalar-arity? true}}
   '[<
     <=
     >
     >=
     abs
     acos
     and
     asin
     atan
     atan2
     bit-and
     bit-and-not
     bit-clear
     bit-flip
     bit-not
     bit-or
     bit-set
     bit-shift-left
     bit-shift-right
     bit-xor
     cbrt
     ceil
     cos
     cosh
     cummax
     cummin
     cumprod
     cumsum
     eq
     ;; equals ;; leaving this one out. not clear its signature is right.
     even?
     exp
     expm1
     ;; fill-range ;; this one has an odd return value, not a column
     finite?
     floor
     get-significand
     hypot
     identity
     ieee-remainder
     infinite?
     log
     log10
     log1p
     logistic
     mathematical-integer?
     max
     min
     nan?
     neg?
     next-down
     next-up
     normalize
     not
     not-eq
     odd?
     or
     ;; percentiles ;; returns one value per percentage, not one per row
     pos?
     pow
     quot
     rem
     rint
     round
     shift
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
     unsigned-bit-shift-right
     zero?] {:lift-fn lift-op :optional-args {:return-ds? true}}})
