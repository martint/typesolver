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
import org.weakref.solver.Expression.Symbol;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * E.g., used for Array, Map and Row
 */
public record ParametricTypeCovariantCoercion(String type)
        implements CoercionRule
{
    @Override
    public Optional<Match> matches(Expression from, Expression to)
    {
        if (from instanceof Application(Expression fromHead, List<Expression> fromArguments) &&
                to instanceof Application(Expression toHead, List<Expression> toArguments) &&
                fromHead instanceof Symbol(String fromName) && fromName.equals(type) &&
                toHead instanceof Symbol(String toName) && toName.equals(type) &&
                fromArguments.size() == toArguments.size()) {

            List<Constraint> constraints = new ArrayList<>();
            for (int i = 0; i < fromArguments.size(); i++) {
                constraints.add(new Subtype(fromArguments.get(i), toArguments.get(i)));
            }

            return Optional.of(new Match(constraints, Map.of()));
        }
        return Optional.empty();
    }

    @Override
    public String toString()
    {
        return type + "(@T1, ..., @Tn) <: " + type + "(@U1, ..., @Un) <=> @T1 <: @U1, ..., @Tn <: @Un";
    }
}
