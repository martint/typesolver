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

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.weakref.solver.Expression.apply;
import static org.weakref.solver.Expression.literal;
import static org.weakref.solver.Expression.symbol;
import static org.weakref.solver.Expression.variable;
import static org.weakref.solver.PatternMatcher.match;

public class PatternMatcherTest
{
    @Test
    void testSymbol()
    {
        assertThat(match(symbol("a"), symbol("a")))
                .isPresent()
                .hasValue(Map.of());

        assertThat(match(symbol("a"), symbol("b")))
                .isEmpty();
    }

    @Test
    void testVariable()
    {
        assertThat(match(variable("@v"), symbol("a")))
                .isPresent()
                .hasValue(Map.of("@v", symbol("a")));

        assertThat(match(variable("@v"), variable("@t")))
                .isPresent()
                .hasValue(Map.of("@v", variable("@t")));

        assertThat(match(variable("@v"), apply("varchar", variable("@t"))))
                .isPresent()
                .hasValue(Map.of("@v", apply("varchar", variable("@t"))));
    }

    @Test
    void testApplication()
    {
        assertThat(match(
                apply("varchar", variable("@t")),
                apply("varchar", variable("@u"))))
                .isPresent()
                .hasValue(Map.of("@t", variable("@u")));

        assertThat(match(
                apply("varchar", variable("@t")),
                apply("varchar", literal(10))))
                .isPresent()
                .hasValue(Map.of("@t", literal(10)));

        assertThat(match(
                apply("map", variable("@t"), variable("@t")),
                apply("map", literal(10), literal(20))))
                .isEmpty();

        assertThat(match(
                apply("map", variable("@t"), variable("@t")),
                apply("map", apply("decimal", List.of(literal(10), variable("@s"))),
                        apply("decimal", List.of(variable("@p"), literal(20))))))
                .isEmpty();

        assertThat(match(
                apply("map", variable("@t"), variable("@t")),
                apply("map", apply("decimal", List.of(variable("@p"), variable("@s"))),
                        apply("decimal", List.of(literal(10), literal(20))))))
                .isEmpty();
    }
}
