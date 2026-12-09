(ns tablecloth.column.internal-test
  (:require [tablecloth.column.internal :refer [return-scalar-or-column]]
            [tablecloth.column.api.column :refer [column?]]
            [tech.v3.datatype.functional :as fun]
            [midje.sweet :refer [fact =>]]))

(fact "return-scalar-or-column turns reader results into columns"
      (column? (return-scalar-or-column (fun/+ [1 2 3] 1))) => true
      (vec (return-scalar-or-column (fun/+ [1 2 3] 1))) => [2 3 4])

(fact "return-scalar-or-column passes scalars through"
      (return-scalar-or-column 6.0) => 6.0
      (return-scalar-or-column true) => true)

(fact "return-scalar-or-column is hidden from generated docs"
      (:no-doc (meta #'return-scalar-or-column)) => true)
