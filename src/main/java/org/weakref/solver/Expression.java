/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.weakref.solver;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Unified sealed interface for all expressions in the type system.
 * This includes both type expressions and value expressions (numeric, string, boolean).
 * Constructor-agnostic: no built-in knowledge of specific types.
 */
public sealed interface Expression
{
    /**
     * Variable with name beginning with '@'.
     * Can represent a type variable or a parameter variable (numeric, string, etc.)
     */
    record Variable(String name)
            implements Expression
    {
        public Variable
        {
            if (!name.startsWith("@")) {
                throw new IllegalArgumentException("Variable name must start with '@': " + name);
            }
        }

        @Override
        public String toString()
        {
            return name;
        }
    }

    /**
     * Atomic symbol (e.g., "bigint", "decimal", "row", "function").
     */
    record Symbol(String name)
            implements Expression
    {
        @Override
        public String toString()
        {
            return name;
        }
    }

    /**
     * Application: head applied to arguments.
     * Supports variadic arguments.
     * Can represent type application (e.g., array(integer)) or operation application.
     */
    record Application(Expression head, List<Expression> arguments)
            implements Expression
    {
        public Application
        {
            arguments = List.copyOf(arguments);
        }

        @Override
        public String toString()
        {
            return head +
                    arguments.stream()
                            .map(Expression::toString)
                            .collect(Collectors.joining(", ", "(", ")"));
        }
    }

    /**
     * Function type with parameter types and return type.
     * This is a type-level construct representing function types.
     * <p>
     * Variadic semantics:
     * - If isVariadic is true, the last parameter type repeats zero or more times
     * - variadicParameterType contains the element type for the variadic parameter
     */
    record FunctionType(
            List<Expression> parameterTypes,
            boolean isVariadic,
            Optional<Expression> variadicParameterType,
            Expression returnType)
            implements Expression
    {
        public FunctionType
        {
            parameterTypes = List.copyOf(parameterTypes);
            if (isVariadic && variadicParameterType.isEmpty()) {
                throw new IllegalArgumentException("Variadic function must have variadicParameterType");
            }
            if (!isVariadic && variadicParameterType.isPresent()) {
                throw new IllegalArgumentException("Non-variadic function cannot have variadicParameterType");
            }
        }

        @Override
        public String toString()
        {
            return "(" +
                    parameterTypes.stream()
                            .map(Expression::toString)
                            .collect(Collectors.joining(", ", "(", isVariadic ? ", ..." : ")")) +
                    ")->" + returnType;
        }
    }

    /**
     * Literal numeric value (integer).
     */
    record Literal(int value)
            implements Expression
    {
        @Override
        public String toString()
        {
            return Integer.toString(value);
        }
    }

    /**
     * Binary operation over expressions.
     * Can represent arithmetic operations (for numeric parameters) or other operations.
     */
    record BinaryOperation(BinaryOperator operator, Expression left, Expression right)
            implements Expression
    {
        @Override
        public String toString()
        {
            String operator = switch (this.operator) {
                case ADD -> "+";
                case SUBTRACT -> "-";
                case MULTIPLY -> "*";
                case DIVIDE -> "/";
                case LESS_THAN -> "<";
                case LESS_THAN_OR_EQUAL -> "<=";
                case GREATER_THAN -> ">";
                case GREATER_THAN_OR_EQUAL -> ">=";
                case EQUAL -> "==";
                case NOT_EQUAL -> "!=";
            };

            return "(" + left + " " + operator + " " + right + ")";
        }
    }

    enum BinaryOperator
    {
        // Arithmetic
        ADD,
        SUBTRACT,
        MULTIPLY,
        DIVIDE,

        // Comparison (for relations)
        LESS_THAN,
        LESS_THAN_OR_EQUAL,
        GREATER_THAN,
        GREATER_THAN_OR_EQUAL,
        EQUAL,
        NOT_EQUAL
    }

    static Expression substitute(Expression expression, Map<String, Expression> substitutions)
    {
        return switch (expression) {
            case Application application -> new Application(
                    substitute(application.head(), substitutions),
                    application.arguments().stream()
                            .map(argument -> substitute(argument, substitutions))
                            .toList());
            case Literal literal -> literal;
            case Symbol symbol -> symbol;
            case Variable variable -> {
                if (substitutions.containsKey(variable.name())) {
                    yield substitute(substitutions.get(variable.name()), substitutions);
                }
                else {
                    yield variable;
                }
            }
            case BinaryOperation binary -> operation(binary.operator(), substitute(binary.left(), substitutions), substitute(binary.right(), substitutions));
            default -> throw new UnsupportedOperationException("not yet implemented");
        };
    }

    static Variable variable(String name)
    {
        return new Variable(name);
    }

    static Symbol symbol(String name)
    {
        return new Symbol(name);
    }

    static Application apply(String constructorName, List<Expression> arguments)
    {
        return new Application(symbol(constructorName), arguments);
    }

    static Application apply(String constructorName, Expression... arguments)
    {
        return apply(constructorName, List.of(arguments));
    }

    static Literal literal(int value)
    {
        return new Literal(value);
    }

    static BinaryOperation operation(BinaryOperator operator, Expression left, Expression right)
    {
        return new BinaryOperation(operator, left, right);
    }

    static FunctionType function(List<Expression> parameterTypes, Expression returnType)
    {
        return new FunctionType(parameterTypes, false, Optional.empty(), returnType);
    }

    static FunctionType variadicFunction(
            List<Expression> parameterTypes,
            Expression variadicParameterType,
            Expression returnType)
    {
        return new FunctionType(parameterTypes, true, Optional.of(variadicParameterType), returnType);
    }
}
