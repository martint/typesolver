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

import static org.weakref.solver.Expression.apply;
import static org.weakref.solver.Expression.symbol;
import static org.weakref.solver.Expression.variable;

public class SolverTest
{
    @Test
    void testPrimitiveType()
    {
        TypeSystem typeSystem = new TypeSystem();
        Solver solver = new Solver(typeSystem);

        Solver.Result result = solver.solve(List.of(new Subtype(
                symbol("integer"),
                variable("@T"))));

        // => T should be integer
        System.out.println(result);
    }

    @Test
    void testVarchar()
    {
        TypeSystem typeSystem = new TypeSystem();
        Solver solver = new Solver(typeSystem);

        Solver.Result result = solver.solve(List.of(new Subtype(
                symbol("varchar(10)"),
                apply("varchar", variable("@T")))));

        // => T should be 10
        System.out.println(result);
    }

    @Test
    void testPrimitiveCommonSuperType()
    {
        TypeSystem typeSystem = new TypeSystem();
        Solver solver = new Solver(typeSystem);

        Solver.Result result = solver.solve(List.of(
                new Subtype(
                        symbol("integer"),
                        variable("@T")),
                new Subtype(
                        symbol("smallint"),
                        variable("@T"))));

        // => T should be integer
        System.out.println(result);
    }

    @Test
    void testPrimitiveAndDecimalCommonSuperType()
    {
        TypeSystem typeSystem = new TypeSystem();
        Solver solver = new Solver(typeSystem);

        Solver.Result result = solver.solve(List.of(
                new Subtype(
                        symbol("integer"),
                        variable("@T")),
                new Subtype(
                        symbol("decimal(3,0)"),
                        variable("@T"))));

        // => T should be decimal(10,0)
        System.out.println(result);
    }
}
