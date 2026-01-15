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

import org.weakref.solver.type.ArrayType;
import org.weakref.solver.type.BigintType;
import org.weakref.solver.type.DecimalType;
import org.weakref.solver.type.IntegerType;
import org.weakref.solver.type.MapType;
import org.weakref.solver.type.RowType;
import org.weakref.solver.type.SmallintType;
import org.weakref.solver.type.TinyintType;
import org.weakref.solver.type.TypeConstructor;
import org.weakref.solver.type.VarcharType;

import java.util.List;

import static org.weakref.solver.Expression.BinaryOperator.LESS_THAN_OR_EQUAL;
import static org.weakref.solver.Expression.BinaryOperator.SUBTRACT;
import static org.weakref.solver.Expression.apply;
import static org.weakref.solver.Expression.operation;
import static org.weakref.solver.Expression.variable;

public class TypeSystem
{
    private final List<TypeConstructor> types = List.of(
            TinyintType.CONSTRUCTOR,
            SmallintType.CONSTRUCTOR,
            IntegerType.CONSTRUCTOR,
            BigintType.CONSTRUCTOR,
            DecimalType.CONSTRUCTOR,
            VarcharType.CONSTRUCTOR,
            MapType.CONSTRUCTOR,
            ArrayType.CONSTRUCTOR,
            RowType.CONSTRUCTOR
    );

    private final List<CoercionRule> coercions = List.of(
            new PrimitiveTypeCoercion("tinyint", "smallint"),
            new PrimitiveTypeCoercion("tinyint", "integer"),
            new PrimitiveTypeCoercion("tinyint", "bigint"),
            new PrimitiveTypeCoercion("smallint", "integer"),
            new PrimitiveTypeCoercion("smallint", "bigint"),
            new PrimitiveTypeCoercion("integer", "bigint"),
            new ParametricTypeCovariantCoercion("row"),
            new ParametricTypeCovariantCoercion("array"),
            new ParametricTypeCovariantCoercion("map"),
            new PatternCoercion(
                    apply("varchar", variable("@n1")),
                    apply("varchar", variable("@n2")),
                    List.of(
                            // n1 <= n2
                            new NumericRelation(operation(LESS_THAN_OR_EQUAL, variable("@n1"), variable("@n2"))))),
            new PatternCoercion(
                    apply("decimal", variable("@p1"), variable("@s1")),
                    apply("decimal", variable("@p2"), variable("@s2")),
                    List.of(
                            // p1 - s1 <= p2 - s2
                            new NumericRelation(operation(
                                    LESS_THAN_OR_EQUAL,
                                    operation(
                                            SUBTRACT, variable("@p1"),
                                            variable("@s1")),
                                    operation(
                                            SUBTRACT, variable("@p2"),
                                            variable("@s2")))),
                            // s1 <= s2
                            new NumericRelation(operation(LESS_THAN_OR_EQUAL, variable("@s1"), variable("@s2")))
                    )));

    public List<CoercionRule> coercions()
    {
        return coercions;
    }

    static void main()
    {
        TypeSystem typeSystem = new TypeSystem();

        System.out.println("=== Types ===");
        for (TypeConstructor type : typeSystem.types) {
            System.out.println(type);
        }
        System.out.println();

        System.out.println("=== Coercions ===");
        for (CoercionRule coercion : typeSystem.coercions) {
            System.out.println(coercion);
        }
    }
}
