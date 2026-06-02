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
import io.trino.lib.TrinoPreset;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.weakref.solver.Expression.BinaryOperator.GREATER_THAN_OR_EQUAL;
import static org.weakref.solver.Expression.BinaryOperator.SUBTRACT;
import static org.weakref.solver.Expression.apply;
import static org.weakref.solver.Expression.literal;
import static org.weakref.solver.Expression.operation;
import static org.weakref.solver.Expression.symbol;
import static org.weakref.solver.Expression.variable;
import static org.weakref.solver.Kind.TYPE;

public class TypeSystemTest
{
    @Test
    void testCoercionPlanCarriesInstantiatedPatternConditions()
    {
        assertThat(TrinoPreset.typeSystem().coercionPlan(symbol("integer"), apply("decimal", literal(10), literal(0))))
                .hasValueSatisfying(plan -> {
                    assertThat(plan.kind()).isEqualTo(CoercionPlan.Kind.DIRECT);
                    assertThat(plan.steps())
                            .singleElement()
                            .isInstanceOfSatisfying(CoercionPlan.DirectRule.class, direct -> {
                                assertThat(direct.ruleId()).isEqualTo("pattern:integer->decimal(@p, @s)");
                                assertThat(direct.conditions()).containsExactly(
                                        new NumericRelation(operation(
                                                GREATER_THAN_OR_EQUAL,
                                                operation(SUBTRACT, literal(10), literal(0)),
                                                literal(10))));
                            });
                });
    }

    @Test
    void testVariadicConstructorExpandsTemplatePerArgument()
    {
        TypeSystem typeSystem = TrinoPreset.typeSystem();

        assertThat(typeSystem.instantiateValidationConstraints(apply("row", variable("@x"), variable("@y"))))
                .containsExactly(
                        new RequireKind("@x", TYPE),
                        new RequireKind("@y", TYPE));

        assertThat(typeSystem.instantiateValidationConstraints(apply("row", symbol("integer"))))
                .isEmpty();

        assertThat(typeSystem.instantiateValidationConstraints(apply("row")))
                .isEmpty();
    }

    @Test
    void testFrameworkSolvesConstraintsWithNoRegisteredTypes()
    {
        TypeSystem typeSystem = new TypeSystem(List.of(), List.of());
        assertThat(typeSystem.types()).isEmpty();
        assertThat(typeSystem.coercions()).isEmpty();

        Solver solver = new Solver(typeSystem);
        Solver.SolveOutcome outcome = solver.solveOutcome(List.of(
                new Subtype(variable("@X"), variable("@Y"))));
        assertThat(outcome).isNotNull();
    }
}
