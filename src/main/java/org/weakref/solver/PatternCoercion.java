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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

public record PatternCoercion(Expression fromPattern, Expression toPattern, List<Constraint> constraints)
        implements CoercionRule
{
    @Override
    public Optional<Match> matches(Expression from, Expression to)
    {
        Optional<Map<String, Expression>> fromMatch = PatternMatcher.match(fromPattern, from);
        Optional<Map<String, Expression>> toMatch = PatternMatcher.match(toPattern, to);

        if (fromMatch.isEmpty() || toMatch.isEmpty()) {
            return Optional.empty();
        }

        // Note: it is very important to keep the world of variables in the pattern with those in the input expressions separate
        //       Otherwise, unification may incorrectly think two variables are the same when they are not
        Map<String, Expression> patternSubstitutions = new HashMap<>();
        Map<String, Expression> expressionSubstitutions = new HashMap<>();

        for (String variable : Stream.concat(fromMatch.get().keySet().stream(), toMatch.get().keySet().stream()).distinct().toList()) {
            if (fromMatch.get().containsKey(variable) && toMatch.get().containsKey(variable)) {
                Unifier.Result unification = Unifier.unify(fromMatch.get().get(variable), toMatch.get().get(variable));
                switch (unification) {
                    case Unifier.Success success -> {
                        patternSubstitutions.put(variable, fromMatch.get().get(variable)); // pick one side (either could work)
                        expressionSubstitutions.putAll(success.bindings());
                    }
                    case Unifier.Failure _ -> {
                        return Optional.empty();
                    }
                }
            }
            else if (fromMatch.get().containsKey(variable)) {
                patternSubstitutions.put(variable, fromMatch.get().get(variable));
            }
            else {
                patternSubstitutions.put(variable, toMatch.get().get(variable));
            }
        }

        return Optional.of(new Match(
                constraints.stream()
                        .map(constraint -> constraint.apply(patternSubstitutions))
                        .toList(),
                expressionSubstitutions));
    }

    @Override
    public String toString()
    {
        return fromPattern + " <: " + toPattern + " <=> " + constraints;
    }
}
