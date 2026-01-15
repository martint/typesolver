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

import org.weakref.solver.Expression.Symbol;
import org.weakref.solver.Expression.Variable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class PatternMatcher
{
    public static Optional<Map<String, Expression>> match(Expression pattern, Expression expression)
    {
        Map<String, Expression> substitutions = new HashMap<>();
        if (match(pattern, expression, substitutions)) {
            return Optional.of(substitutions);
        }

        return Optional.empty();
    }

    private static boolean match(Expression pattern, Expression expression, Map<String, Expression> substitutions)
    {
        if (pattern instanceof Variable(String name)) {
            if (substitutions.containsKey(name)) {
                // TODO: need to
                //      1) see if it matches structurally
                //      2) unify the previous substitution with the new expression
                //      3) track expression-side substitutions and return that separately from pattern-side substitutions.
                return substitutions.get(name).equals(expression);
            }
            else {
                substitutions.put(name, expression);
                return true;
            }
        }

        if (pattern instanceof Symbol(String patternSymbol) && expression instanceof Symbol(String expressionSymbol)) {
            return patternSymbol.equals(expressionSymbol);
        }

        if (pattern instanceof Expression.Literal(int patternValue) && expression instanceof Expression.Literal(int expressionValue)) {
            return patternValue == expressionValue;
        }

        if (pattern instanceof Expression.Application(Expression patternHead, List<Expression> patternArguments) &&
                expression instanceof Expression.Application(Expression expressionHead, List<Expression> expressionArguments)) {
            if (patternArguments.size() != expressionArguments.size()) {
                return false;
            }
            if (!match(patternHead, expressionHead, substitutions)) {
                return false;
            }
            for (int i = 0; i < patternArguments.size(); i++) {
                if (!match(patternArguments.get(i), expressionArguments.get(i), substitutions)) {
                    return false;
                }
            }
            return true;
        }

        if (pattern instanceof Expression.FunctionType(List<Expression> parameterTypes, boolean isVariadic, Optional<Expression> variadicParameterType, Expression returnType) && expression instanceof Expression.FunctionType expressionFunctionType) {
            if (parameterTypes.size() != expressionFunctionType.parameterTypes().size()) {
                return false;
            }
            for (int i = 0; i < parameterTypes.size(); i++) {
                if (!match(parameterTypes.get(i), expressionFunctionType.parameterTypes().get(i), substitutions)) {
                    return false;
                }
            }

            if (isVariadic != expressionFunctionType.isVariadic()) {
                return false;
            }

            if (isVariadic && expressionFunctionType.isVariadic()) {
                if (!match(
                        variadicParameterType.orElseThrow(),
                        expressionFunctionType.variadicParameterType().orElseThrow(),
                        substitutions)) {
                    return false;
                }
            }

            return match(returnType, expressionFunctionType.returnType(), substitutions);
        }

        return false;
    }
}
