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

import org.weakref.solver.Expression.Application;
import org.weakref.solver.Expression.Literal;
import org.weakref.solver.Expression.Symbol;
import org.weakref.solver.Expression.Variable;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

public class Unifier
{
    public static Result unify(Expression left, Expression right)
    {
        Map<String, Expression> bindings = new HashMap<>();

        Queue<Entry> queue = new ArrayDeque<>();
        queue.add(new Entry(left, right));

        while (!queue.isEmpty()) {
            Entry entry = queue.poll();

            left = Expression.substitute(entry.left, bindings);
            right = Expression.substitute(entry.right, bindings);

            Map<String, Expression> newBindings = new HashMap<>();
            switch (new Entry(left, right)) {
                case Entry(Expression leftExpression, Expression rightExpression) when leftExpression.equals(rightExpression) -> { continue; }
                case Entry(Variable(String leftName), Expression rightExpression) when !contains(rightExpression, leftName) -> newBindings.put(leftName, rightExpression);
                case Entry(Expression leftExpression, Variable(String rightName)) when !contains(leftExpression, rightName) -> newBindings.put(rightName, leftExpression);
                case Entry(Application(Expression leftHead, List<Expression> leftArguments), Application(Expression rightHead, List<Expression> rightArguments)) -> {
                    if (leftArguments.size() != rightArguments.size()) {
                        return new Failure(left, right);
                    }
                    queue.add(new Entry(leftHead, rightHead));
                    for (int i = 0; i < leftArguments.size(); i++) {
                        queue.add(new Entry(leftArguments.get(i), rightArguments.get(i)));
                    }
                }
                case Entry(Symbol _, Symbol _), Entry(Literal _, Literal _) -> { return new Failure(left, right); }
                default -> { return new Failure(left, right); }
            }

            if (!newBindings.isEmpty()) {
                combine(bindings, newBindings);
            }
        }

        return new Success(bindings);
    }

    private static void combine(Map<String, Expression> bindings, Map<String, Expression> newBindings)
    {
        for (Map.Entry<String, Expression> entry : bindings.entrySet()) {
            Expression substituted = Expression.substitute(entry.getValue(), newBindings);
            entry.setValue(substituted);
        }
        bindings.putAll(newBindings);
    }

    private static boolean contains(Expression expression, String variable)
    {
        return switch (expression) {
            case Variable(String name) -> name.equals(variable);
            case Literal _ -> false;
            case Symbol _ -> false;
            case Application(Expression head, List<Expression> arguments) -> contains(head, variable) || arguments.stream().anyMatch(argument -> contains(argument, variable));
            default -> throw new UnsupportedOperationException("not yet implemented");
        };
    }

    private record Entry(Expression left, Expression right) {}

    public sealed interface Result
            permits Success, Failure
    {
    }

    public record Success(Map<String, Expression> bindings)
            implements Result
    {
    }

    public record Failure(Expression left, Expression right)
            implements Result
    {
    }
}
