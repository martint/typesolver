* Solver
  * Initialized with a set of constraints
  * Iterative applies rules to simplify constraints until no more rules apply
  * Produces either a solution (mapping from variables to types/numbers) or fails
  * Invokes constraint handlers, which operate on an Environment
* Environment
  * Maintains state of variable -> bounds mappings
  * Methods to look up or update bounds
* Constraint
  * RequireKind
  * Subtype
  * NumericRelation
  * CastExists
  * Comparable
  * Orderable
* Type Expressions
  * Variable
  * Symbol
  * Literal (numeric
  * Application
  * Function
  * BinaryOperation
* Type constructors
  * Constraints on arguments. E.g, decimal(p,s): 38 >= p >= s >= 0
                
* Handlers for CastExists, Subtype, Comparable, Orderable for:
  * FunctionType
  * ArrayType
  * MapType
  * RowType
  
                                   
* SubType
  * For Array: SubType(array(T), array(U)) iif SubType(T, U)
  * For Varchar(n): SubType(varchar(p1), varchar(p2)) iif p1 <= p2
  * For Varchar: SubType(varchar(p), varchar) forall p
  * For Decimal: SubType(decimal(p1, s1), decimal(p2, s2)) iif p1 - s1 <= p2 - s2 and s1 <= s2
  * For function types: SubType(f1 -> r1, f2 -> r2) iif SubType(r1, r2) and for all i, SubType(f2_i, f1_i)
  * For row types: SubType(row{a1:T1, ...}, row{a1:U1, ...}) iif for all ai, SubType(Ti, Ui)
          

* Types:
  * Value types
    * Primitive types: int, bigint, boolean
    * Parametric types: decimal(p,s), varchar(n), array(T), map(K,V), row{a1:T1, a2:T2, ...}
  * Function types: (T1, T2, ...) -> R
