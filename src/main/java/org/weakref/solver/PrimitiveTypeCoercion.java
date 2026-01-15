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

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.weakref.solver.Expression.symbol;

public record PrimitiveTypeCoercion(String fromType, String toType)
        implements CoercionRule
{
    @Override
    public Optional<Match> matches(Expression from, Expression to)
    {
        if (from instanceof Symbol(String fromName) &&
                to instanceof Symbol(String toName) &&
                fromName.equals(fromType) && toName.equals(toType)) {
            return Optional.of(new Match(List.of(), Map.of()));
        }
        else if (from instanceof Symbol(String fromName) &&
                to instanceof Variable(String variable) &&
                fromName.equals(fromType)) {
            return Optional.of(new Match(List.of(), Map.of(variable, symbol(fromType))));
        }
        else if (from instanceof Variable(String variable) &&
                to instanceof Symbol(String toName) &&
                toName.equals(toType)) {
            return Optional.of(new Match(List.of(), Map.of(variable, symbol(fromType))));
        }

        return Optional.empty();
    }

    @Override
    public String toString()
    {
        return fromType + " <: " + toType;
    }
}
