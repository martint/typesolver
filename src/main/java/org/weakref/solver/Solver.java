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

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;

public class Solver
{
    private final TypeSystem typeSystem;

    public Solver(TypeSystem typeSystem)
    {
        this.typeSystem = typeSystem;
    }

    public Result solve(List<Constraint> constraints)
    {
        Queue<Constraint> currentBatch = new ArrayDeque<>(constraints);
        Queue<Constraint> nextBatch = new ArrayDeque<>();

        Map<String, Bounds> variableBounds = new HashMap<>();
        
        while (!currentBatch.isEmpty()) {
            // TODO: Substitute known values into the constraint
            //       If the constraint is satisfied, continue
            //       If the constraint cannot be satisfied, throw an error
            //       If the constraint cannot be decided yet, break it into smaller constraints and add them to nextBatch
            switch (currentBatch.poll()) {
                case RequireKind constraint -> {
                    Bounds bounds = variableBounds.get(constraint.variable());
                    switch (bounds) {
                        case TypeBounds _ when constraint.kind() != Kind.TYPE -> throw new IllegalStateException("Expected " + constraint.variable() + " to be of kind TYPE");
                        case NumericBounds _ when constraint.kind() != Kind.NUMBER -> throw new IllegalStateException("Expected " + constraint.variable() + " to be of kind NUMBER");
                        case null -> variableBounds.put(constraint.variable(), switch (constraint.kind()) {
                            case TYPE -> new TypeBounds();
                            case NUMBER -> new NumericBounds();
                        });
                        default -> {} // satisfied
                    }
                }
                case RequireComparable constraint -> throw new UnsupportedOperationException("not yet implemented");
                case RequireOrderable constraint -> throw new UnsupportedOperationException("not yet implemented");
                case NumericRelation constraint -> throw new UnsupportedOperationException("not yet implemented");
                case Subtype constraint -> {
                    Subtype substituted = substitute(constraint, variableBounds);

                    List<CoercionRule.Match> matches = typeSystem.coercions().stream()
                            .map(coercion -> coercion.matches(substituted.subtype(), substituted.supertype()))
                            .filter(Optional::isPresent)
                            .map(Optional::get)
                            .toList();

                    if (matches.isEmpty()) {
                        nextBatch.add(substituted);
                    }
                    else if (matches.size() == 1) {
                        CoercionRule.Match match = matches.getFirst();
                        nextBatch.addAll(match.constraints());

                        System.out.println("Match: " + match);
                        // TODO: apply any variable bindings from the match to variable bounds
                    }
                    else {
                        // TODO: multiple matches. Consider each alternative and their associated constraints
                        //  - for any constraints that are common to all alternatives, add them to nextBatch
                        //  - for constraints that differ, keep them as alternatives to be resolved later
                        System.out.println(matches);
                        throw new UnsupportedOperationException("not yet implemented");
                    }
                }
            }
        }

        return new Result(variableBounds, nextBatch.stream().toList());
    }

    private Subtype substitute(Subtype constraint, Map<String, Bounds> variableBounds)
    {
        return new Subtype(
                substitute(constraint.subtype(), variableBounds),
                substitute(constraint.supertype(), variableBounds));
    }

    private Expression substitute(Expression expression, Map<String, Bounds> variableBounds)
    {
        return expression; // TODO
    }

    public record Result(Map<String, Bounds> variableBounds, List<Constraint> nextBatch) { }
}
