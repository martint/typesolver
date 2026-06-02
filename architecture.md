# Architecture

## Overview

This project is a constraint-based type solver aimed at SQL-style type analysis rather than general-purpose Hindley-Milner inference.

The active architecture is the implementation under `src/main/java/org/weakref/solver`. It is designed around:

- a generic expression AST for types and numeric parameters
- declarative coercion rules
- a delayed-refinement solver that accumulates bounds and alternatives
- bounded polymorphic function signatures
- overload resolution on top of signature matching
- a small library-facing registration facade for embedders

## Framework vs Preset

The code splits cleanly into two layers:

1. **Framework** — `org.weakref.solver.*`. Type-agnostic machinery: AST, constraints, solver, registry (`TypeSystem`), facade (`TypeLibrary`), polymorphic signatures (`TypeScheme`), overload resolver (`FunctionResolver`), and generic rule *mechanisms* (`SelfCoercion`, `PrimitiveTypeCoercion`, `ParametricTypeCovariantCoercion`, `PatternCoercion`). The framework knows nothing about `integer`, `bigint`, `decimal`, `varchar`, or any other concrete SQL type.

2. **Preset(s)** — separate packages (one per dialect). Concrete type catalogs, coercion rule *instances*, function signatures, and overload policies, all assembled through the framework's public registration API (`TypeLibrary.builder().registerType(...)`, `.registerCoercion(...)`, `.registerCast(...)`, `.registerFunction(...)`).

The only shipped preset today is [`io.trino.lib.TrinoPreset`](src/main/java/io/trino/lib/TrinoPreset.java), which registers ~26 Trino types, the full implicit-coercion matrix, cast-only conversions (varchar parsing, integer narrowing, json ↔ structural), and operator / scalar-function signatures. Its concrete value-type records live under `io.trino.lib.type`.

For a deeper walk-through of the design (algorithms, data flow, an end-to-end worked example), see [design.md](design.md).

Embedders use the preset via:

```java
TypeLibrary library = TrinoPreset.install(TypeLibrary.builder())
        .registerFunction("my_fn", ...)
        .build();
```

To add a new SQL dialect, write a new preset (e.g. `io.trino.lib` → some analogous `com.example.postgres.lib`) — no changes to the `org.weakref.solver` framework code are required.

## Design Goals

The design centers on a few ideas:

- Treat types as symbolic expressions, not hard-coded Java classes with ad hoc special cases everywhere.
- Represent coercions and subtype relationships declaratively where possible.
- Delay commitment when multiple coercion paths are possible.
- Let numeric parameters such as `decimal(p, s)` and `varchar(n)` participate in the same solver.
- Support SQL-specific constructs such as positional row types and bounded polymorphic function signatures.

## Core Model

### Expressions

The core AST lives in [src/main/java/org/weakref/solver/Expression.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/Expression.java).

Important expression forms:

- `Variable`: symbolic unknowns such as `@T`, `@p`, `@R`
- `Symbol`: atomic types such as `integer`, `bigint`, `boolean`
- `Application`: parametric types such as `decimal(p, s)`, `varchar(n)`, `array(T)`, `map(K, V)`
- `Row`: positional row type with any number of fields; field names are optional metadata
- `AnyRow`: wildcard row family, rendered as `row(*)`
- `FunctionType`: function signature shape
- `Literal` and `BinaryOperation`: numeric parameter expressions and guards

### Constraints

The solver works over constraints in [src/main/java/org/weakref/solver/Constraint.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/Constraint.java).

Key constraint forms:

- `Subtype(a, b)`: `a` can be coerced to `b`
- `ExactType(@T, expr)`: bind a type variable exactly
- `RequireKind(@x, TYPE|NUMBER)`: kind discipline
- `NumericRelation(expr)`: numeric guards such as `p - s >= 10`
- `Choice`: delayed disjunction of alternatives

## Main Components

### Type System

[src/main/java/org/weakref/solver/TypeSystem.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/TypeSystem.java) is the registry of:

- available type constructors
- constructor validation constraints
- declarative coercion rules
- candidate witness generation for lower/upper bound reasoning

It knows about:

- primitive widening (`tinyint -> smallint -> integer -> bigint`)
- parametric covariance for `array`, `map`, and positional `row`
- pattern-based coercions for `decimal` and `varchar`
- constructor validation for things like decimal precision/scale

It also exposes `coercionsFrom(...)` and `coercionsTo(...)`, which are used to build possible witnesses for type variables.

### Library API

[src/main/java/org/weakref/solver/TypeLibrary.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/TypeLibrary.java) is the embedder-facing facade.

It lets a query engine:

- register type constructors
- register coercion rules
- register named function signatures
- resolve a function call by name and argument types
- reuse the same configured `TypeSystem` for direct solver queries

The intended usage is:

1. build a library with the engine's types/coercions/functions
2. call `resolveFunction(name, arguments)` during analysis
3. consume the returned coercion plans and bindings in the engine

### Solver

[src/main/java/org/weakref/solver/Solver.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/Solver.java) is the core engine.

Its job is to:

- maintain variable state for type and numeric variables
- process a worklist of constraints
- refine domains of possible type witnesses
- keep ambiguous coercions as delayed alternatives
- propagate numeric bounds and simple difference constraints
- materialize concrete type and numeric solutions when possible

The solver uses:

- `TypeVariableState` and `NumericVariableState` to track per-variable state
- `Domain` and `Alternative` to represent restricted sets of possible witnesses
- `Choice` for deferred coercion branches
- A `mustBeRow` flag on type-variable state to represent the `@R <: row(*)` restriction
- `SubtypeOracle` to provide cached subtype classification
- `DomainRefiner`, `ChoiceSimplifier`, and `SolverMaterializer` to keep refinement, choice pruning, and result materialization separate from the main worklist loop
- `NumericPropagator` (sibling module) for interval arithmetic and difference-constraint propagation on numeric variables

The solver is intentionally not a simple one-pass unifier. It combines:

- exact bindings when forced
- lower and upper bounds
- domain intersection
- guarded alternatives
- post-processing materialization

The solver also distinguishes three high-level outcomes:

- `Satisfied`: all current constraints discharged
- `Unsatisfied`: constraints proven inconsistent
- `Incomplete`: no contradiction found, but deferred choices/guards remain

That separation is important for overload resolution, because "this candidate does not match" is no longer conflated with "the solver crashed or hit a bug."

### Matching and Unification

Two helpers support rule application:

- [PatternCoercion.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/PatternCoercion.java) for guarded coercion rules
- [Unifier.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/Unifier.java) for structural unification

These are used both for coercion rules and for domain intersection.

### Polymorphic Signatures

[src/main/java/org/weakref/solver/TypeScheme.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/TypeScheme.java) represents bounded polymorphic signatures.

A `TypeScheme` contains:

- quantified variables
- side constraints on those variables
- a type, typically a `FunctionType`

Example shape:

```text
function(@R, @R) -> boolean
where @R <: row(*)
```

Matching a call against a scheme works by:

1. instantiating fresh variables
2. adding the scheme constraints
3. adding `Subtype(actualArg, formalArg)` constraints
4. solving
5. materializing the inferred bindings and return type

### Overload Resolution

[src/main/java/org/weakref/solver/FunctionResolver.java](/Users/martin/projects/typesolver/src/main/java/org/weakref/solver/FunctionResolver.java) sits above `TypeScheme`.

It resolves a call against multiple candidate signatures by:

1. trying each candidate independently
2. discarding non-matches, remembering incompletes for diagnostics
3. among applicable candidates, running a pairwise dominance filter using a pluggable [`Specificity`](src/main/java/org/weakref/solver/Specificity.java) comparator
4. if exactly one candidate survives, returning the chosen signature, return type, argument coercions, and inferred bindings; otherwise reporting ambiguity

The framework ships one built-in specificity: `Specificity.BY_COERCION_COUNT`, which prefers candidates requiring fewer coercions and otherwise reports `INCOMPARABLE`. That's the minimal universal ordering; everything else is dialect-specific and lives in a preset. Presets plug their comparator in via `TypeLibrary.Builder.withSpecificity(...)`, typically chaining onto the default with `Specificity#then`.

`TrinoPreset.install(...)` wires in [`TrinoSpecificity`](src/main/java/io/trino/lib/TrinoSpecificity.java) automatically, which ports the algorithm from Trino's own [`FunctionSpecificityComparator`](https://github.com/trinodb/trino/pull/28791) — bidirectional bound-signature forwardability followed by a structural declared-signature comparison covering concrete-vs-variable, equality patterns, and fixed-vs-variadic tie-breaking.

Successful resolution returns planner-facing `CoercionPlan` values per argument:

- `CoercionPlan(sourceType, targetType, steps)`
- `DirectRule(...)` steps for primitive/direct coercions
- `Structural(...)` steps for recursive coercions such as `array`, `map`, and `row`

This is intended to be operational output for a planner, not just debug text.

## Row Types

Rows are represented as positional products, not name-based records.

Important properties:

- a row has any number of fields
- each field has an optional name plus a type
- names are metadata only
- coercion is positional and requires equal arity

Current row coercion rule:

```text
row(T1, ..., Tn) <: row(U1, ..., Un)
iff
T1 <: U1, ..., Tn <: Un
```

The wildcard `row(*)` means "some row of any shape" and is used as a family bound, not as an open row.

That distinction matters:

- `row(*)` is a permissive family restriction
- `@R <: row(*)` means "`@R` must be some specific row type"
- `row(*)` is not stored as a preferred witness during domain narrowing

## Numeric Parameters

Numeric parameters are first-class.

The solver currently supports:

- interval bounds
- equality and inequality propagation
- simple difference constraints such as `p - s >= 10`
- constructor-driven validation constraints
- materialization of numeric values when bounds are sufficiently tight

This is enough to support current decimal/varchar behavior, though it is still a lightweight numeric solver rather than a general theorem prover.

All numeric reasoning lives in [NumericPropagator.java](src/main/java/org/weakref/solver/NumericPropagator.java), a sibling of `Solver`. It exposes three primitives — `evaluate` (try to decide a relation against current bounds), `propagate` (push bounds across a difference constraint), and `process` (the full dispatch called from `Solver` when it encounters a `NumericRelation`).

## Current Capabilities

The solver currently supports:

- primitive widening
- `varchar(n)` coercion via numeric bounds
- `decimal(p, s)` coercion via symbolic numeric guards
- `array`, `map`, and positional `row` covariance/subtyping
- common supertype/common subtype reasoning for primitives and several parametric types
- delayed alternatives for ambiguous coercions
- wildcard rows via `row(*)`
- bounded row-polymorphic function signatures
- overload resolution with a pluggable `Specificity` (framework default: coercion-count; Trino preset: full structural comparator ported from PR #28791)
- three-layer cast modeling (implicit coercion → explicit-only casts → compositional casts via `RequireCastableTo`/`RequireCastableFrom`)
- calculated return types via `Expression.evaluate` (e.g. `varchar(n1 + n2)` for concat)
- materialized type and numeric bindings from solver results
- structural repeated-variable pattern matching in coercion/pattern helpers
- higher-order function types (`FunctionType` in argument and return positions)

## Current Limits

The system is intentionally incomplete in a few places:

- numeric solving is still interval/difference based, not fully symbolic
- rows are closed positional rows only; there is no open-row model
- function resolution is currently a library layer, not yet integrated into a larger catalog/planner model
- no incremental solving — each `resolveFunction` call is independent

## Recommended Mental Model

The easiest way to think about the architecture is as a stack:

1. `Expression`: symbolic language for types and numeric parameters
2. `Constraint`: facts and requirements over those expressions
3. `TypeSystem`: declarative typing and coercion knowledge
4. `Solver`: satisfiability, refinement, and materialization
5. `TypeScheme`: one polymorphic signature matched against one call
6. `FunctionResolver`: best-match selection across many signatures

That separation is intentional. It keeps the low-level solver generic while allowing SQL-specific behaviors, such as wildcard rows and overload resolution, to be layered on top.
