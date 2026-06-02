# Typesolver — Design Document

> This is the internal design reference. For a higher-level "what is this project and how do I use it" overview, see [architecture.md](architecture.md).

## 1. Motivation

SQL engines spend a lot of code on the same handful of type questions:

- "Does this value fit in this parameter?" (argument coercion)
- "What type does `x + y` have when `x` and `y` are different numeric types?" (arithmetic promotion + calculated return types)
- "Which overload of `cardinality` applies here?" (overload resolution)
- "Can I cast a `json` to a `map(varchar, integer)`?" (compositional casts)
- "What's the common supertype of these `CASE` branches?" (variable inference)

Most implementations hard-code the answers. Trino, for example, scatters them across `TypeCoercion`, `SignatureBinder`, `FunctionBinder`, dozens of `*Operators` classes, `DecimalCasts`, and so on — with special cases for every parametric type (decimal precision arithmetic, varchar length propagation, map covariance).

The premise of typesolver is that **most of these questions are the same question in disguise**: given a system of constraints about types and their parameters, find an assignment that satisfies them. We encode types as symbolic expressions, coercion rules declaratively, and let a constraint solver do the work.

The result isn't a full Hindley–Milner system. It's narrower and more pragmatic — aimed at SQL's two-level type model (types + numeric parameters inside types), multi-overload function resolution, and planner-friendly output (concrete coercion plans rather than just yes/no answers).

## 2. Layers

The code is laid out in three concentric rings:

```
┌──────────────────────────────────────────────────────────┐
│  io.trino.lib          — Trino dialect                    │
│   ├─ TrinoPreset.java          (registration)             │
│   ├─ TrinoOperators.java       (+, -, =, <, etc.)         │
│   ├─ TrinoScalarFunctions.java (abs, length, concat, …)   │
│   └─ type/*.java               (value-type records)       │
├──────────────────────────────────────────────────────────┤
│  org.weakref.solver    — generic framework                │
│   ├─ Expression, Constraint, Kind       (language)        │
│   ├─ Solver, NumericPropagator          (engine)          │
│   ├─ TypeSystem, CoercionRule           (registry)        │
│   ├─ TypeScheme, FunctionResolver       (resolution)      │
│   └─ TypeLibrary                        (facade)          │
└──────────────────────────────────────────────────────────┘
```

**The framework has zero references to specific SQL type names.** It knows about the shape "a symbol", not about `"integer"`; about "a parametric constructor", not about `"decimal"`. All concrete knowledge lives in the preset. This makes it straightforward to add a PostgreSQL preset, a DuckDB preset, etc. — no solver changes needed.

## 3. The expression language

Everything the solver reasons about is an `Expression`. Types and numeric parameters share the AST.

### 3.1 Variants

| Variant            | Example                           | Purpose                                                         |
| ------------------ | --------------------------------- | --------------------------------------------------------------- |
| `Variable`         | `@T`, `@p1`                       | Unknown; names begin with `@`. Always one of two *kinds*.       |
| `Symbol`           | `integer`, `boolean`              | Atomic type name.                                               |
| `Application`      | `array(integer)`, `decimal(10, 2)`| Named type constructor applied to arguments.                    |
| `Row`              | `row(int, varchar)`               | Positional product. Field names are optional metadata.          |
| `AnyRow`           | `row(*)`                          | Row-family wildcard — "some row, shape TBD."                    |
| `FunctionType`     | `(int, int) -> bigint`            | Function signature shape, possibly variadic.                    |
| `Literal`          | `42`                              | Integer literal, used for numeric parameters and guards.        |
| `BinaryOperation`  | `@p - @s + 1`, `@a <= @b`         | Arithmetic or comparison over numeric sub-expressions.          |
| `RowField`         | `a: int`                          | Helper for `Row`, not an `Expression` itself.                   |

### 3.2 Kinds

A variable is either **TYPE-kind** (ranges over type expressions) or **NUMBER-kind** (ranges over integers). The two never unify. A variable's kind is inferred from its first usage, and can be asserted via `RequireKind(@x, TYPE|NUMBER)` — which parametric type constructors use to force e.g. `decimal(@p, @s)`'s arguments into NUMBER kind.

### 3.3 Why not two ASTs

One unified AST means one unified substitution operation, one unified solver, and structural recursion can bottom out on anything. The cost is that every switch statement has to handle the irrelevant cases — but they're usually a single `default -> {}` branch.

## 4. The constraint language

The solver's work list consists of `Constraint` values. Nine variants, each handling one kind of fact:

| Constraint                          | Meaning                                        | Produced by                              |
| ----------------------------------- | ---------------------------------------------- | ---------------------------------------- |
| `Subtype(a, b)`                     | `a` is coercible to `b`                        | `TypeScheme` (argument binding), rules   |
| `ExactType(@x, t)`                  | bind `@x` to `t`                               | `SelfCoercion`, `PrimitiveTypeCoercion`  |
| `NumericRelation(op)`               | comparison over numerics                       | `PatternCoercion` guards                 |
| `Choice(alternatives)`              | disjunction — pick one of these                | `Solver` when multiple rules match       |
| `RequireKind(@x, TYPE\|NUMBER)`     | kind discipline                                | `TypeConstructor` validation             |
| `RequireComparable(@x)`             | `@x` supports `=`                              | Polymorphic signatures                   |
| `RequireOrderable(@x)`              | `@x` supports `<`                              | Polymorphic signatures                   |
| `RequireCastableTo(a, b)`           | cast `a → b` exists                            | Rule guards (e.g. `json → row`)          |
| `RequireCastableFrom(b, a)`         | same as above, swapped                         | Rule guards                              |

### 4.1 Substitution vs rewrite

Each constraint supports two operations:

- **`apply(substitutions)`** — replace bound variables, leave unbound alone. Used in the solver loop to freshen a dequeued constraint with everything learned since it was enqueued.
- **`rewrite(mappings)`** — total substitution, throws if a variable is missing. Used when instantiating a scheme or rule with fresh variables — at that point every variable is expected to be in the mapping.

This asymmetry is important: the solver's `apply` must tolerate partial knowledge (that's the whole point of delayed refinement); rule instantiation's `rewrite` must fail loudly if the fresh-variable map is incomplete (that would be a bug).

## 5. Type registration

A working system needs three registrations:

### 5.1 Type constructors

Each registered type is a `TypeConstructor`. The factory methods `PrimitiveTypeConstructor` and `ParametricTypeConstructor` cover the common cases.

A constructor carries:

- a **name** (`"integer"`, `"decimal"`, `"array"`);
- a list of **formal parameter names** (possibly empty);
- a list of **validation constraints** that always hold for any instance of this type — e.g. `decimal` carries `RequireKind(@p, NUMBER)`, `RequireKind(@s, NUMBER)`, `@p >= @s`, `@p >= 1`, `@p <= 38`, `@s >= 0`.

When the solver encounters `decimal(10, 2)` in a problem, it walks the expression via `enqueueValidationConstraints` and injects those constraints into the work list — exactly once per distinct expression, tracked by a `validatedExpressions` set on the solver state.

This is how the type constructor's invariants get enforced without explicit wiring by the user: just registering the constructor is enough.

### 5.2 Coercion rules

`CoercionRule` is an interface with one method:

```java
Optional<Match> matches(VariableAllocator allocator, Expression from, Expression to);
```

If the rule applies to the given `(from, to)` pair, it returns a `Match` with (a) the constraints that must hold for the coercion to be valid, and (b) an optional `CoercionPlan` describing the runtime conversion.

Four built-in rule implementations cover the SQL-typical shapes:

- **`SelfCoercion`** — reflexivity. Also handles bare-variable cases (`@X ≤ integer` → bind `@X = integer`).
- **`PrimitiveTypeCoercion(fromName, toName)`** — one atomic widening, e.g. `tinyint → smallint`.
- **`ParametricTypeCovariantCoercion(name)`** — covariance for a constructor, e.g. `array(@T) ≤ array(@U) ⇔ @T ≤ @U`.
- **`PatternCoercion(fromPattern, toPattern, constraints)`** — declarative "iff" rules such as the decimal widening `decimal(@p1, @s1) ≤ decimal(@p2, @s2) ⇔ @p1 - @s1 ≤ @p2 - @s2 AND @s1 ≤ @s2`.

Presets compose these into whatever widening table the dialect needs.

### 5.3 Cast rules

Cast rules are identical in shape to coercion rules but live in a separate list. The `TypeSystem.castPlan` method consults coercion rules first (an implicit conversion is always a valid explicit cast) and falls back to cast-only rules. Cast-only rules encode conversions Trino exposes via `CAST` but not as implicit promotion — e.g. `varchar → integer`, `bigint → integer` (narrowing), `json → array(T)`.

### 5.4 Function signatures

Functions are registered as `TypeScheme` values under a name. Multiple schemes per name are the overload set — `FunctionResolver` picks among them at resolution time.

## 6. The solver

`Solver.solve(List<Constraint>)` is the engine. It works in two phases:

### 6.1 Work-list phase

A standard work list: pop a constraint, dispatch based on its variant:

```
loop:
  constraint = work_list.poll()
  constraint = constraint.apply(current_substitutions)     # freshen
  enqueue_validation_constraints(constraint)               # inject type-constructor rules
  switch constraint:
    case ExactType    -> bind the variable (fail if conflict)
    case RequireKind  -> create/verify variable of that kind
    case Subtype      ->
       if both sides are variables: add bounds
       if one side is variable + other is AnyRow: apply row family restriction
       if one side is variable + other is concrete: add bound + constrain domain
       if both concrete: match rules → discharge, defer, or branch
    case NumericRelation -> NumericPropagator.process(...)
    case Choice       -> filter infeasible alternatives, prune dominated, collapse or defer
    case Require{Comparable,Orderable} -> mark the variable type-kind
    case RequireCastableTo/From        -> park pending until sides are ground
```

Each arm may:
- Discharge the constraint (nothing to do);
- Add derived constraints to the work list;
- Bind a variable, potentially cascading work (any existing pending constraint referencing that variable will be freshened next time it's dequeued);
- Park the constraint in the **pending** list for later reconciliation;
- Throw `UnsatisfiableException`.

### 6.2 Reconcile phase

Once the work list is empty, the solver iterates:

1. **Refine restricted domains.** For each variable with a restricted `Domain`:
   - Drop alternatives whose guards are infeasible.
   - Apply `DomainRefiner.applyRowRestriction` if the variable is row-restricted.
   - If nothing is being enqueued (work list empty), run `DomainRefiner.pruneDominatedAlternatives` — prefer maximal witnesses when the variable has only upper bounds, minimal when it has only lower bounds.
   - If the domain collapses to one alternative, bind the variable and enqueue its guards.

2. **Revisit pending constraints.** For each parked constraint:
   - Substitute current bindings.
   - If it's now resolvable (e.g. a `Subtype` became `int ≤ bigint` once `@X = int`), requeue it.
   - If it's a `NumericRelation`, call `NumericPropagator.propagate` and `.evaluate` to see if new bounds or a proof emerged.
   - Simplify `Choice`s whose guards now resolve.

Reconciliation loops until nothing changes. Then we exit with a `Result`.

### 6.3 Outcomes

`Solver.solveOutcome` wraps the raw `Result` in one of three shapes:

- **`Satisfied`** — work list empty and all pending constraints are satisfied given current bindings.
- **`Incomplete`** — no contradiction, but some pending constraints can't be discharged yet (e.g. a `Subtype` with free variables on both sides).
- **`Unsatisfied`** — a `UnsatisfiableException` was thrown; this candidate is dead.

The `FunctionResolver` needs this three-way split: `Unsatisfied` rules out a candidate, `Satisfied` admits it, `Incomplete` is surfaced to the caller as diagnostic.

### 6.4 Materialization

Once solving succeeds, `SolverMaterializer` does a second pass to produce concrete bindings. Most type variables are already bound; the ones that aren't have restricted domains. The materializer:

1. Orders unresolved variables by smallest domain first (most constrained).
2. Backtracks through alternatives in ranked order (preferring more-specific witnesses when the variable has an upper bound, more-general when it has a lower bound, otherwise lexicographic).
3. At each level, checks feasibility — guards infeasible under the tentative assignment kill the branch.
4. Once a consistent assignment is found, assigns concrete integer values to any remaining numeric variables by solving their pending relations against the now-fixed type choices.

If no assignment exists, throws — this is the only place materialization can fail given a `Satisfied` solver outcome, and represents a choice structure the solver couldn't collapse symbolically.

## 7. Numeric propagation

`NumericPropagator` is the solver's numeric sub-system. It handles all `NumericRelation` work.

### 7.1 Three primitives

- **`evaluate(op, state)`** — try to prove the relation true or false given current bounds. Returns `Optional<Boolean>`. Uses interval arithmetic (`Range` record): for `@a < @b` with `@a ∈ [1, 5]` and `@b ∈ [6, 10]`, it returns `Optional.of(true)` because `5 < 6`.
- **`propagate(op, state)`** — push bounds across the relation, tightening both sides. For `@a < @b`: if `@a ≥ 3`, force `@b ≥ 4`; if `@b ≤ 10`, force `@a ≤ 9`. Returns `true` if any bound changed.
- **`process(op, state)`** — the full dispatch: evaluate, propagate, evaluate again, and if still undetermined either tighten (for `variable op literal` shapes) or park pending.

### 7.2 Shapes it understands

Difference constraints are the big one: most SQL-type guards reduce to `variable op variable + literal` or `variable op literal`, which is the shape a difference-constraint propagator excels at.

The `normalizeComparison` helper recognizes these forms via small record types:

- `LinearTerm(variable, offset)` — an expression like `@p - 3` or `@s`.
- `VariableDifference(leftVariable, rightVariable)` — an expression like `@a - @b`.
- `DifferenceConstraint(operator, leftVariable, rightVariable, literal)` — the normalized form.

Once normalized, `propagateDifferenceAtLeast` / `propagateDifferenceAtMost` update both variables' bounds.

Non-linear shapes (products, divisions with variables, modulo) are evaluated if possible or parked pending.

### 7.3 Why a separate module

Numeric reasoning is a distinct concern with its own algorithms (interval arithmetic, bound propagation), and keeping it out of `Solver.java` means the main dispatch loop reads as a clean constraint-by-constraint translator. The public surface of `NumericPropagator` is only three methods — callers can't accidentally reach into its internals.

## 8. Type-scheme matching

A `TypeScheme` is a polymorphic signature — quantified variables, side constraints, and a type (typically a `FunctionType`). `TypeScheme.matchFunctionCallOutcome` is how a call like `concat('a', 'b')` is matched against the scheme `concat<T>(T, T) -> T where T orderable`.

Five steps:

1. **Freshen.** Allocate new variables for each quantified parameter and substitute through the scheme. `T` becomes `@v1`, `@v1` becomes the scheme's new quantified variable. This is essential for concurrent matches — two simultaneous calls against the same scheme must not alias each other.

2. **Add argument constraints.** One `Subtype(actualArg[i], formalArg[i])` per argument, then the same for variadic positions.

3. **Add validation constraints.** Walk the scheme's return type to enqueue any constructor validation — this ensures e.g. `decimal(@p, @s)` in the return type still enforces `@p ≥ @s`.

4. **Solve.** Hand the accumulated constraint list to `Solver.solveOutcome`.

5. **Materialize.** Extract resolved formal types, compute a per-argument `CoercionPlan`, evaluate the scheme's return type against the substitution. This includes running `Expression.evaluate` to collapse arithmetic expressions in the return type — e.g. for varchar concatenation `(varchar(n1), varchar(n2)) -> varchar(n1 + n2)`, with `@n1 = 10` and `@n2 = 20`, the return type becomes `varchar(30)`.

The output is a `MatchResult` carrying return type, resolved parameter types, per-argument coercion plans, and the full variable bindings. This feeds directly into `FunctionResolver`.

## 9. Overload resolution

`FunctionResolver.resolveOutcome(candidates, arguments)` tries each candidate independently, classifying results:

- `Satisfied` results are lifted into `Resolution` objects with argument `CoercionPlan`s.
- `Incomplete` results are stored for diagnostics.
- `Unsatisfied` results are discarded.

Then:

- **No matches, no incompletes** → `NoMatch`.
- **No matches, some incompletes** → `Incomplete` (carries the near-misses for diagnostics).
- **One or more matches** → dominance filter using the configured `Specificity`.

### 9.1 Specificity — a pairwise partial order

The framework does not carry any heuristic ranking of its own beyond coercion count. All ranking goes through a single interface:

```java
public interface Specificity {
    Order compare(Resolution left, Resolution right);
    // reversible: compare(a, b) == compare(b, a).reverse()
    // reflexive:  compare(a, a) == EQUIVALENT

    default Specificity then(Specificity next) { ... }   // composition

    Specificity BY_COERCION_COUNT = ...;                 // framework default
    enum Order { MORE_SPECIFIC, LESS_SPECIFIC, EQUIVALENT, INCOMPARABLE; Order reverse(); }
}
```

`FunctionResolver` uses this relation to compute dominance: a candidate survives if no other candidate is `MORE_SPECIFIC` than it. If exactly one survives, that's the `Resolved` answer; otherwise `Ambiguous`.

### 9.2 Default: `BY_COERCION_COUNT`

The framework ships exactly one built-in: prefer candidates with fewer coercions. Any tie on count yields `INCOMPARABLE` — the framework takes no opinion on *which* coercion path is narrower, because that question is dialect-specific.

This is deliberately minimal:

- It's genuinely universal (every type system of any shape prefers fewer conversions).
- It requires zero knowledge of SQL-typical classifications — no "widening is cheaper than parsing," no "structural is expensive," no ranks that privilege one kind of rule over another.
- When dialect-specific tie-breaking matters, a dialect preset layers its own `Specificity` on top using `then(...)`.

A consequence: overloads that require the same number of coercions are reported as `Ambiguous` under the framework default. That's accurate — the framework genuinely has no basis to pick — and dialect presets are expected to sharpen the order for their own type system.

### 9.3 Dialect-specific specificity

A preset wires its comparator through `TypeLibrary.Builder.withSpecificity(...)`. The Trino preset installs its own — [`TrinoSpecificity`](src/main/java/io/trino/lib/TrinoSpecificity.java) — automatically as part of `TrinoPreset.install(...)`:

```java
builder.withSpecificity(Specificity.BY_COERCION_COUNT.then(new TrinoSpecificity(typeSystem())));
```

`TrinoSpecificity` ports the algorithm from Trino's [`FunctionSpecificityComparator`](https://github.com/trinodb/trino/pull/28791). Two phases:

1. **Bidirectional bound-signature forwardability.** Try to bind each candidate's *bound* formal types to the *declared* form of the other candidate. Only one direction binds → that direction wins. Neither binds → `INCOMPARABLE`. Both bind (mutually specific) → phase 2.
2. **Structural declared-signature comparison.** Walk the two schemes positionally:
   - Concrete types beat type variables.
   - Two concretes: the side that coerces TO the other is narrower (via `TypeSystem.coercionPlan`).
   - Parametric types with matching base & arity recurse into parameters.
   - Numeric literals beat numeric parameter variables (e.g. `decimal(3, 1)` beats `decimal(p, s)`).
   - Equality patterns: if scheme A's quantified-variable-sharing set is a superset of scheme B's (e.g. A has `(T, T)` and B has `(T, U)`), A imposes strictly more equalities and is narrower.
   - Fixed arity beats variadic as a final tiebreak.

Dialects other than Trino would write their own `Specificity` following the same shape — likely reusing large parts of `TrinoSpecificity`'s structural walk if their type systems are SQL-flavored, or writing something entirely different for non-SQL use cases. None of this logic belongs in the framework, so none of it is there.

### 9.4 What used to be here

Earlier iterations of this library had a `ResolutionPolicy` interface returning full `ResolutionOutcome` values, plus a public `CoercionCategory` enum (`EXACT`/`NUMERIC_WIDENING`/`DIRECT`/`STRUCTURAL`/`ROW_FAMILY`) used by a scalar-severity default ranking. Both were removed: they encoded dialect-specific heuristics at the framework level, leaked SQL conventions into the public API, and gave `FunctionResolver` more responsibility than it needed. The current shape — a pairwise relation plus a dominance loop owned by `FunctionResolver` — is strictly smaller and matches the design used by Trino's own overload resolver (see `FunctionSpecificityComparator`).

### 9.5 Specificity laws

Implementations of `Specificity` must satisfy two laws. Both are stated in the JavaDoc; restating them here with rationale:

**Reversibility.** For all `a, b`: `compare(a, b).reverse() == compare(b, a)`. In plain English, the relation must be symmetric under flipping — you can't get `MORE_SPECIFIC` both ways.

Violating reversibility gives the dominance loop non-deterministic results: `a` dominates `b`, and `b` also dominates `a`, so both are filtered out and no resolution survives. This is exactly the bug Trino PR #28791 fixed (in their `isMoreSpecificThan` it was asymmetric by design, leading to iteration-order-dependent answers). The reversibility law prevents that class of bug entirely.

**Reflexivity.** For all `a`: `compare(a, a) == EQUIVALENT`. Every candidate is equivalent to itself. Violating this makes a candidate dominate itself, which would empty the survivor set.

**What the laws don't require.** Transitivity is explicitly *not* required. The `INCOMPARABLE` case exists precisely because pairs of candidates can be genuinely unrelated, and forcing transitivity would collapse `INCOMPARABLE` into `EQUIVALENT` — incorrect. This is also why the comparator is expressed as a `partial order` rather than a `Comparator<Resolution>` (Java's `Comparator` contract requires total order and transitivity).

**Composition.** `Specificity#then` preserves both laws automatically, as long as both operands satisfy them:

- Reversibility: `first.then(second).compare(a, b).reverse() == first.then(second).compare(b, a)` because if `first.compare(a, b)` returns `MORE_SPECIFIC`, `first.compare(b, a)` returns `LESS_SPECIFIC` (by first's reversibility), and neither falls through to `second`. If `first` returns `INCOMPARABLE`/`EQUIVALENT` on both, the result comes from `second`, which is reversible by assumption.
- Reflexivity: `compare(a, a)` in `first` returns `EQUIVALENT`, which falls through to `second.compare(a, a)` = `EQUIVALENT`.

This is why the recommended pattern is `Specificity.BY_COERCION_COUNT.then(DialectSpecificity)` — you can freely layer comparators and the laws hold by construction.

## 10. Coercion plans and cast modeling

### 10.1 CoercionPlan anatomy

A `CoercionPlan` is what the planner gets back — a data tree describing the runtime conversion for one argument. Three kinds:

- **`EXACT`** — no conversion, empty steps.
- **`DIRECT`** — a single `DirectRule` step carrying a rule ID (for logging/explain) and any residual guard conditions.
- **`DERIVED`** — structural, one `Structural` step per layer, each with the constructor name and per-argument child plans.

So `array(tinyint) → array(bigint)` comes back as:

```
CoercionPlan[DERIVED] {
  steps: [
    Structural("array", children: [
      CoercionPlan[DIRECT] { steps: [DirectRule("primitive:tinyint->bigint")] }
    ])
  ]
}
```

The engine walks this tree to emit actual cast operations. The library carries no runtime execution — it's purely metadata.

### 10.2 Three layers of cast modeling

"Cast" means two related but distinct things in SQL:

1. **Implicit coercion** — the compiler automatically converts a value when a formal type expects a different-but-related type. Example: passing `smallint` to a function expecting `bigint`.
2. **Explicit cast** — the user wrote `CAST(x AS target)` or the equivalent. The type system approves conversions that wouldn't happen implicitly but are still semantically meaningful. Example: `CAST(bigint AS integer)` (narrowing), `CAST(varchar AS date)` (parsing).
3. **Compositional cast** — a cast on a container type that decomposes into casts on the element types. Example: `CAST(json AS array(integer))` is valid iff `json → integer` is itself a valid cast.

The library models all three through the same `CoercionRule` interface, but registers them in three separate lists on `TypeSystem`:

| Layer | List | Consulted by | Example rule |
|---|---|---|---|
| Implicit | `coercions` | `Solver` for `Subtype` constraints | `PrimitiveTypeCoercion("tinyint", "smallint")` |
| Explicit | `castRules` | `TypeSystem.castPlan`, as a fallback after implicit | `PrimitiveTypeCoercion("bigint", "integer")` (narrowing) |
| Compositional | either list | Embedded in other rules via `RequireCastableTo` / `RequireCastableFrom` guards | `PatternCoercion(array(@T), json, [RequireCastableTo(@T, json)])` |

`TypeSystem.castPlan(from, to)` resolves explicit casts with this precedence:

1. Try the implicit coercions first (any implicit conversion is also a valid explicit cast).
2. If no implicit rule matches, scan `castRules`.
3. For each matching cast rule, pre-check its guards against ground types — rejecting plans whose guards are definitively unsatisfiable (e.g. `RequireCastableTo(@T, json)` where `@T` is bound to `date` and no `date → json` cast exists).

The compositional case is what makes `json → array(date)` fail cleanly even though `json → array(T)` is registered: the rule's `RequireCastableTo(@T, json)` guard has to hold, and `date → json` doesn't exist, so the rule doesn't apply when `@T` grounds to `date`.

### 10.3 Calculated return types

Function signatures can have return types that are arithmetic expressions over the scheme's quantified variables:

```java
// varchar concat: varchar(n1), varchar(n2) -> varchar(n1 + n2)
new TypeScheme(
    List.of(variable("@n1"), variable("@n2")),
    List.of(),
    function(
        List.of(apply("varchar", variable("@n1")), apply("varchar", variable("@n2"))),
        apply("varchar", operation(ADD, variable("@n1"), variable("@n2")))));
```

After `TypeScheme.matchFunctionCallOutcome` solves for the bindings, it substitutes them through the return-type expression, then calls `Expression.evaluate` — which recursively folds `BinaryOperation` nodes whose operands are both `Literal` into a single `Literal`. With `@n1 = 10` and `@n2 = 20`, `varchar(@n1 + @n2)` substitutes to `varchar(10 + 20)`, then evaluates to `varchar(30)`.

This is how Trino's precision/scale arithmetic works for decimals too. `TrinoOperators.decimalAdditiveScheme` encodes:

```
precision = min(38, max(p1-s1, p2-s2) + max(s1, s2) + 1)
scale     = max(s1, s2)
```

directly as a tree of `BinaryOperation` nodes in the scheme's return type. When the scheme matches a concrete call, all four of `p1`, `s1`, `p2`, `s2` are bound to integer literals, `Expression.evaluate` folds the tree, and the return type comes out as a fully-ground `decimal(P, S)`.

`evaluate` handles `ADD`, `SUBTRACT`, `MULTIPLY`, `DIVIDE`, `MIN`, `MAX`. Comparison operators don't reduce (they're for relations, not arithmetic). Division by zero short-circuits to leave the expression un-reduced rather than throwing. Expressions with unbound variables are left untouched — reduction only happens when both sides of an operator are ground literals.

## 11. Row types

Row handling has subtle semantics worth calling out:

- **Positional, not named.** `row(varchar, integer)` and `row(a varchar, b integer)` unify. Field names are metadata for display/inspection; coercion is purely positional.
- **Invariant in field types** in `Unifier`, but **covariant** in `Solver.processConcreteSubtype` (structurally decomposes into field-wise subtype). This inconsistency is intentional — unification has to be exact (two rows "are the same" or not), but subtyping allows field-wise coercion.
- **Arity-strict.** `row(int, varchar)` is *not* a subtype of `row(int)` — there's no width subtyping. Arity mismatch is immediate failure.
- **`AnyRow` is a family wildcard, not an open row.** It means "some row, shape unknown." A variable restricted to AnyRow accepts any row as a witness but can never itself be bound to AnyRow directly — it must eventually commit to a concrete row shape. This is how functions like `row_equality<R <: row(*)>(R, R) -> boolean` work.

## 12. Unknown and the universal rule

The `unknown` type is the type of `NULL`. It's registered as a primitive constructor with no coercions *from* any specific type, but with a single universal coercion rule:

```java
new PatternCoercion(symbol("unknown"), variable("@X"), List.of())
```

This is read as "unknown is a subtype of anything." When the solver sees `Subtype(unknown, @T)`, it matches this rule with no guards, producing a single-witness `CoercionResult` — which effectively makes `NULL` flow into any type position without a specific cast rule being required.

Matching needs a small hack: when a generic pattern matches against an UNKNOWN source and there's no specific `ExactType` bind, the coercion query emits a wildcard so downstream domain narrowing sees a non-empty result.

## 13. The preset layer

`TrinoPreset` assembles a concrete Trino-flavored library. Its role:

- **`typeConstructors()`** — registers 26 types. Primitives (`tinyint`, `smallint`, `integer`, `bigint`, `real`, `double`, `number`, `varchar` (unbounded), `char`, `varbinary`, `boolean`, `date`, `time`/`time_with_tz`, `timestamp`/`timestamp_with_tz`, `interval_*`, `json`, `uuid`, `ipaddress`, `unknown`) plus parametrics (`varchar(n)`, `char(n)`, `decimal(p, s)`, `time(p)`, `timestamp(p)`, `array`, `map`, `row`).

- **`coercionRules()`** — the implicit conversion matrix. Integer-family widening chain, decimal widening (pattern rule), varchar-length widening, char widening, temporal widening, integer/decimal → number, covariance for `array`/`map`/`row`, plus a handful of cross-family rules (`date → timestamp`, etc.).

- **`castRules()`** — everything that needs `CAST(…)` but isn't implicit. Varchar parsing/formatting (number ↔ varchar, date ↔ varchar, etc.), integer narrowing, json ↔ structural types (including a custom `JsonToRowCastRule` for field-by-field compositional cast), and cross-family casts like `uuid ↔ varchar`.

- **`TrinoOperators.register(...)`** — registers `+ - * / % -_unary`, comparisons, `and/or/not`, `||` concatenation with calculated length, `coalesce`, `subscript`, plus all the temporal-arithmetic and decimal-arithmetic signatures with Trino-accurate precision/scale formulas.

- **`TrinoScalarFunctions.register(...)`** — ~170 scalar function signatures across 12 categories.

Adding a new SQL dialect is a matter of writing a new preset.

## 14. Example: `abs(decimal(10, 2))`

Let's trace a resolution through the system.

**Input:** `library.resolveFunction("abs", [apply("decimal", literal(10), literal(2))])`

**Registered overloads (Trino preset):**
```
abs(tinyint)  -> tinyint
abs(smallint) -> smallint
abs(integer)  -> integer
abs(bigint)   -> bigint
abs(real)     -> real
abs(double)   -> double
abs(number)   -> number
abs<p, s>(decimal(p, s)) -> decimal(p, s)
```

**Step 1.** `FunctionResolver.resolveOutcome` tries each scheme. Every one except the last and `abs(number)` fails `TypeScheme.matchFunctionCallOutcome` with arity mismatch or an unsatisfiable `Subtype(decimal(10, 2), symbol(X))`.

**Step 2.** The decimal scheme freshens: `@p → @v1`, `@s → @v2`. New type: `function(decimal(@v1, @v2)) -> decimal(@v1, @v2)`. Constraints from the decimal constructor: `RequireKind(@v1, NUMBER), RequireKind(@v2, NUMBER), @v1 ≥ @v2, @v1 ≥ 1, @v1 ≤ 38, @v2 ≥ 0`.

**Step 3.** Argument binding adds `Subtype(decimal(10, 2), decimal(@v1, @v2))`.

**Step 4.** Solver runs:
- Dispatches `Subtype`; both sides are concrete applications with matching head. The generic `PatternCoercion` for decimal widening doesn't apply reflexively, but `ParametricTypeCovariantCoercion("decimal")` — wait, decimal is registered with a `PatternCoercion`, not a covariant rule. So the pattern rule fires, yielding guards `10 - 2 ≤ @v1 - @v2 AND 2 ≤ @v2`.
- Actually, `SelfCoercion` fires first and handles the positional unification: `@v1 = 10, @v2 = 2`. All the decimal validation constraints evaluate to true.
- Work list drains.

**Step 5.** `abs(number)` overload also matches because decimal widens implicitly to number.

**Step 6.** `FunctionResolver` ranks:
- `abs<p, s>(decimal(p, s))` — 0 coercions (exact match).
- `abs(number)` — 1 coercion (decimal → number, `DIRECT` category).

Fewer-coercions wins → picks the decimal overload.

**Step 7.** Materialization: `@v1 = 10`, `@v2 = 2`. Return type `decimal(@v1, @v2)` substitutes to `decimal(10, 2)`.

**Output:** `Resolved(Resolution{returnType: decimal(10, 2), argumentCoercions: [EXACT], ...})`.

## 15. Design trade-offs

### 15.1 What this solver does not do

- **No full unification with higher-order variables.** Variables stand only for types or integers; we don't solve for type constructors themselves. `array(@T) ≤ @C` with `@C` unbound would fail — we can't infer `@C = @arrayConstructor`.
- **No general theorem proving over integers.** `NumericPropagator` handles comparisons, difference constraints, and arithmetic with ground operands; it can't reason about e.g. non-linear constraints like `@p * @s ≥ 100`.
- **No row width subtyping, no open rows.** Rows are closed positional products. Changing this would require real record-type inference machinery.
- **No incremental solving.** Each call to `solve` starts from scratch. For interactive planners this is fine; for heavier workloads some caching at the `SubtypeOracle` level helps.

### 15.2 What falls out naturally

- **Common supertypes** for `IF`/`COALESCE` — just introduce a fresh variable and add `Subtype(branch_i, @T)` for each branch; the solver finds the minimal upper bound.
- **Calculated return types** — `Expression.evaluate` collapses arithmetic in a return type. Combined with substitution, `varchar(@n1 + @n2)` with `@n1 = 10`, `@n2 = 20` just works.
- **Compositional casts** — `RequireCastableTo`/`RequireCastableFrom` plus the three-tier cast lookup compose so that `array(int) → json` automatically works once `int → json` is registered.
- **UNKNOWN propagation** — one universal pattern rule (`unknown ≤ @X`) replaces dozens of per-type `unknown → Foo` entries.
- **Ambiguity detection** — when two candidates tie on every ranking dimension, they surface as `Ambiguous`. No custom code needed.

## 16. Reading guide

If you're onboarding, read in this order:

1. **`Expression.java`** — the vocabulary. Everything below speaks this language.
2. **`Constraint.java`** + the nine subtype files — what the solver accepts.
3. **`CoercionRule.java` + `CoercionPlan.java`** — how coercions are declared and reported.
4. **`TypeSystem.java`** — the registry.
5. **`Solver.java`** + **`NumericPropagator.java`** — the engine. Read the `solve` loop first, then the reconcile helpers, then the numeric propagator.
6. **`TypeScheme.java`** — how a polymorphic signature matches a call.
7. **`FunctionResolver.java`** — overload picking on top.
8. **`TypeLibrary.java`** — the facade that ties it together.
9. **`io/trino/lib/TrinoPreset.java`** — a worked example of all of the above.

The test suite under `src/test/java` is the fastest way to see every feature exercised. Start with `SolverTest`, then `TypeSchemeTest`, `FunctionResolverTest`, and finally the preset-specific tests for dialect behavior.

## 17. Writing a dialect preset

A preset is a collection of registrations against `TypeLibrary.Builder` plus (optionally) a dialect-specific `Specificity`. The framework imposes no constraints on package layout — `io.trino.lib` is the one shipped example; a hypothetical Postgres preset could live in `com.example.postgres.lib` or anywhere else.

### 17.1 Minimum viable preset

Three things to register, in order:

```java
public final class MyDialectPreset {
    public static TypeLibrary.Builder install(TypeLibrary.Builder builder) {
        // 1. Type constructors.
        builder.registerType(BooleanType.CONSTRUCTOR);
        builder.registerType(IntegerType.CONSTRUCTOR);
        // ...

        // 2. Coercion rules (implicit). Register SelfCoercion first so reflexivity
        // short-circuits the scan, then the dialect's widening chain, pattern rules,
        // and structural covariance.
        builder.registerCoercion(new SelfCoercion());
        builder.registerCoercion(new PrimitiveTypeCoercion("tinyint", "smallint"));
        // ...

        // 3. Cast rules (explicit-only). Everything that needs CAST(..) but isn't implicit.
        builder.registerCast(new PrimitiveTypeCoercion("double", "integer"));  // narrowing
        // ...

        // 4. Function signatures.
        builder.registerFunction("abs", function(List.of(symbol("integer")), symbol("integer")));
        // ...

        // 5. (Optional) Dialect-specific specificity.
        builder.withSpecificity(
            Specificity.BY_COERCION_COUNT.then(new MyDialectSpecificity(...)));

        return builder;
    }
}
```

### 17.2 Adding a new parametric type

For a type like `decimal(p, s)` with its own invariants, extend `ParametricTypeConstructor`:

```java
public record MyDecimalType(int precision, int scale) implements Type {
    public static final TypeConstructor CONSTRUCTOR = new DecimalTypeConstructor();

    public static final class DecimalTypeConstructor extends ParametricTypeConstructor {
        DecimalTypeConstructor() {
            super(
                "decimal",
                List.of("@p", "@s"),
                List.of(
                    new RequireKind("@p", NUMBER),
                    new RequireKind("@s", NUMBER),
                    // p >= s, 1 <= p <= 38, 0 <= s
                    new NumericRelation(operation(GREATER_THAN_OR_EQUAL, variable("@p"), variable("@s"))),
                    new NumericRelation(operation(GREATER_THAN_OR_EQUAL, variable("@p"), literal(1))),
                    new NumericRelation(operation(LESS_THAN_OR_EQUAL, variable("@p"), literal(38))),
                    new NumericRelation(operation(GREATER_THAN_OR_EQUAL, variable("@s"), literal(0)))));
        }

        @Override
        public Type newInstance(List<Argument> arguments) {
            int p = ((NumericArgument) arguments.get(0)).value();
            int s = ((NumericArgument) arguments.get(1)).value();
            return new MyDecimalType(p, s);
        }
    }
}
```

The invariants injected via `constraints()` are added to the solver's work list any time an expression mentioning this constructor shows up in a problem — you don't have to re-assert them per call.

### 17.3 Adding a coercion rule

Most coercions fit one of the four framework rule classes:

| Dialect needs | Use |
|---|---|
| Atomic widening, e.g. `tinyint → smallint` | `PrimitiveTypeCoercion("tinyint", "smallint")` |
| Element-wise decomposition on a parametric type, e.g. `array(T) ≤ array(U) ⇔ T ≤ U` | `ParametricTypeCovariantCoercion("array")` |
| Conditional widening, e.g. `decimal(p1, s1) ≤ decimal(p2, s2) iff guards` | `PatternCoercion(fromPattern, toPattern, List.of(guard1, guard2))` |
| Anything with cross-rule side-conditions | Implement `CoercionRule` directly — see `JsonToRowCastRule` as a worked example |

### 17.4 Dialect-specific specificity

The framework default (`BY_COERCION_COUNT`) is intentionally minimal. If your dialect has preferences like "prefer narrower concrete targets" or "prefer fixed arity over variadic", implement `Specificity` and layer it on top:

```java
public final class MyDialectSpecificity implements Specificity {
    private final TypeSystem typeSystem;
    public MyDialectSpecificity(TypeSystem typeSystem) { this.typeSystem = typeSystem; }

    @Override
    public Order compare(Resolution left, Resolution right) {
        // ... dialect rules
    }
}
```

See `io.trino.lib.TrinoSpecificity` for a full example mirroring Trino's own `FunctionSpecificityComparator`. The main building blocks it uses — all public:

- `scheme()` on each `Resolution` exposes the declared `TypeScheme` including quantified variables.
- `scheme.type()` is the declared `FunctionType` for structural positional comparison.
- `typeSystem.coercionPlan(a, b).isPresent()` gives the coercion direction for concrete types.
- `TypeScheme.matchFunctionCallOutcome(boundFormals, typeSystem)` does the bidirectional forwardability check.
- `Expression.isGround(expr)` distinguishes concrete expressions from variable-containing ones.

### 17.5 Testing

Preset tests belong alongside the preset (e.g. `src/test/java/io/trino/lib/...`). Use `MyDialectPreset.library()` to build a ready-to-query `TypeLibrary` and assert on `resolveFunction` outcomes. For specificity-focused tests, follow `TrinoSpecificityTest`'s pattern — register two competing overloads and assert the winner.

If you need to test framework-default behavior for a specific call (e.g. to verify that a tie is genuinely ambiguous without dialect rules), override the specificity explicitly:

```java
TypeLibrary library = MyDialectPreset.install(TypeLibrary.builder())
    .withSpecificity(Specificity.BY_COERCION_COUNT)   // strip dialect specificity
    .registerFunction("f", ...)
    .build();
```

## 18. Debugging resolution failures

When `resolveFunction` doesn't give the answer you expect, the outcome variant tells you where to look:

### NoMatch

None of the registered overloads applied at all. Common causes:

1. **Arity mismatch.** The call passes a different number of arguments than any candidate accepts. Check `typeLibrary.functions("myFn")` to see what's registered.
2. **No coercion from the argument types.** An actual type can't reach any formal, and no variable could bind it. Drop into `typeSystem.coercionPlan(actualType, formalType)` for each candidate's formal types to see which reach and which don't.
3. **Validation constraints on a type constructor contradict the call.** E.g. calling `decimal_fn(decimal(0, 5))` where the constructor requires `p ≥ s` — the call's types are invalid before any overload is considered.

### Incomplete

A candidate *might* work but the solver couldn't fully bind it — usually because the argument types left a type variable ambiguous. Rare in normal SQL (where call-site types are concrete), more common in embedded-use cases passing variables. The `Incomplete.candidates()` list shows which schemes were still alive at give-up time.

### Ambiguous

Multiple applicable candidates survived dominance. The fix is usually one of:

1. **Add more signatures** so the call matches exactly one. Often a missing overload is the real bug — e.g. `abs` needing its own entry for each concrete numeric type.
2. **Layer a richer specificity.** If your dialect has tie-breaking rules the framework default doesn't know about, write a `Specificity` implementation (see `TrinoSpecificity`).
3. **Strengthen a signature's constraints.** A scheme's quantified variables plus `RequireKind` / `RequireComparable` / etc. can exclude candidates that shouldn't apply.

For investigation: `Ambiguous.candidates()` gives the full `Resolution` for each tied candidate, including `scheme()`, `returnType()`, `argumentCoercions()`, and `typeBindings()`. Logging these side-by-side usually makes the ambiguity obvious.

### Resolved but with a surprising winner

Walk the `Resolution`:

- `resolution.scheme()` — which overload won?
- `resolution.argumentCoercions().get(i).coercionPlan()` — what conversion was applied at each position? The plan's `sourceType`/`targetType`/`kind`/`steps` explain it fully.
- `resolution.typeBindings()` / `.numericBindings()` — which type/numeric variables were bound and to what?

If the specificity picked a candidate you didn't expect, call `yourSpecificity.compare(yourResolution, expectedResolution)` directly to see what dimension fired.

### Stepping into the solver

For the most granular view, invoke the solver directly via `typeLibrary.solve(List.of(/* constraints */))`. The returned `Solver.Result` exposes:

- `materializedTypeVariables()` — what each `@T` resolved to.
- `materializedNumericValues()` — what each numeric variable resolved to.
- `selectedAlternatives()` — which `Alternative` was picked for each variable whose domain had more than one option.
- `nextBatch()` — pending constraints that couldn't be discharged (typically present on `Incomplete` outcomes).

`Solver.solveOutcome(...)` distinguishes `Satisfied` vs `Unsatisfied` vs `Incomplete` without exceptions, which is usually what you want for diagnostics.
