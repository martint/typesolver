package org.weakref.solver.type;

import org.weakref.solver.NumericRelation;

import java.util.List;

import static org.weakref.solver.Expression.BinaryOperator.GREATER_THAN_OR_EQUAL;
import static org.weakref.solver.Expression.BinaryOperator.LESS_THAN_OR_EQUAL;
import static org.weakref.solver.Expression.literal;
import static org.weakref.solver.Expression.operation;
import static org.weakref.solver.Expression.variable;

public record DecimalType(int precision, int scale)
        implements Type
{
    public static TypeConstructor CONSTRUCTOR = new DecimalTypeConstructor();

    static class DecimalTypeConstructor
            extends ParametricTypeConstructor
    {
        public DecimalTypeConstructor()
        {
            super(
                    "decimal",
                    List.of("@p", "@s"),
                    List.of(
                            new NumericRelation(operation(LESS_THAN_OR_EQUAL, variable("@p"), literal(38))),
                            new NumericRelation(operation(GREATER_THAN_OR_EQUAL, variable("@s"), literal(0))),
                            new NumericRelation(operation(LESS_THAN_OR_EQUAL, variable("@s"), variable("@p")))));
        }

        @Override
        public Type newInstance(List<Argument> arguments)
        {
            int precision = ((NumericArgument) arguments.get(0)).value();
            int scale = ((NumericArgument) arguments.get(1)).value();

            if (precision > 38) {
                throw new IllegalArgumentException("Decimal precision cannot be greater than 38: " + precision);
            }
            if (scale < 0) {
                throw new IllegalArgumentException("Decimal scale cannot be negative: " + scale);
            }
            if (scale > precision) {
                throw new IllegalArgumentException("Decimal scale cannot be greater than precision: " + scale + " > " + precision);
            }

            return new DecimalType(precision, scale);
        }
    }
}
