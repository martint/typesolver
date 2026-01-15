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

import org.junit.jupiter.api.Test;
import org.weakref.solver.CoercionRule.Match;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.weakref.solver.Expression.BinaryOperator.LESS_THAN_OR_EQUAL;
import static org.weakref.solver.Expression.apply;
import static org.weakref.solver.Expression.literal;
import static org.weakref.solver.Expression.operation;
import static org.weakref.solver.Expression.symbol;
import static org.weakref.solver.Expression.variable;

public class PatternCoercionTest
{
    @Test
    void test1()
    {
        PatternCoercion coercion = new PatternCoercion(
                apply("varchar", variable("@x")),
                apply("varchar", variable("@y")),
                List.of(new NumericRelation(operation(LESS_THAN_OR_EQUAL, variable("@x"), variable("@y")))));

        assertThat(coercion.matches(
                apply("varchar", literal(10)),
                apply("varchar", literal(20))))
                .isPresent()
                .hasValue(new Match(
                        List.of(
                                new NumericRelation(operation(LESS_THAN_OR_EQUAL, literal(10), literal(20)))),
                        Map.of()));
    }

    @Test
    void test2()
    {
        // map(@pk, @pv) -> map(@pk, @pu)  <=> @pv <: @pu
        PatternCoercion coercion = new PatternCoercion(
                apply("map", variable("@pk"), variable("@pv")),
                apply("map", variable("@pk"), variable("@pu")),
                List.of(new Subtype(variable("@pv"), variable("@pu"))));

        // map(integer,smallint) -> map(@ek,bigint)
        assertThat(coercion.matches(
                apply("map", symbol("integer"), symbol("smallint")),
                apply("map", variable("@ek"), symbol("bigint"))))
                .isPresent()
                .hasValue(new Match(
                        List.of(
                                new Subtype(symbol("smallint"), symbol("bigint"))),
                        Map.of("@ek", symbol("integer"))));

        // map(integer,varchar(10)) -> map(bigint,varchar(20))
        assertThat(coercion.matches(
                apply("map", symbol("integer"), apply("varchar", List.of(literal(10)))),
                apply("map", symbol("bigint"), apply("varchar", List.of(literal(20))))))
                .isEmpty();

        // map(integer,varchar(10)) -> map(integer,varchar(20))
        assertThat(coercion.matches(
                apply("map", symbol("integer"), apply("varchar", List.of(literal(10)))),
                apply("map", symbol("integer"), apply("varchar", List.of(literal(20))))))
                .isPresent()
                .hasValue(new Match(
                        List.of(
                                new Subtype(
                                        apply("varchar", literal(10)),
                                        apply("varchar", literal(20)))),
                        Map.of()));

        // map(integer,varchar(10)) -> map(integer,varchar(@n))
        assertThat(coercion.matches(
                apply("map", symbol("integer"), apply("varchar", List.of(literal(10)))),
                apply("map", symbol("integer"), apply("varchar", List.of(variable("@n"))))))
                .isPresent()
                .hasValue(new Match(
                        List.of(
                                new Subtype(
                                        apply("varchar", literal(10)),
                                        apply("varchar", variable("@n")))),
                        Map.of()));
    }
}
