(ns tablecloth.column.internal
  "Runtime helpers for generated code. Not part of Tablecloth's public API."
  (:require [tech.v3.datatype.argtypes :refer [arg-type]]
            [tablecloth.column.api.column :refer [column]]))

(defn ^:no-doc return-scalar-or-column [item]
  (let [item-type (arg-type item)]
    (if (= item-type :reader)
      (column item)
      item)))
