package org.weakref.solver.type;

import org.weakref.solver.Constraint;

import java.util.List;
import java.util.Optional;

public record RowType(List<Field> fields)
        implements Type
{
    record Field(Optional<String> name, Type type)
    {
    }

    public static TypeConstructor CONSTRUCTOR = new RowTypeConstructor();

    static class RowTypeConstructor
            implements TypeConstructor
    {
        @Override
        public String name()
        {
            return "row";
        }

        @Override
        public List<String> parameters()
        {
            // TODO
            return List.of();
        }

        @Override
        public List<Constraint> constraints()
        {
            // TODO
            return List.of();
        }

        @Override
        public String toString()
        {
            return "row(l1:@T1, ..., ln:@Tn) ∀ @T1, ..., @Tn ∈ TYPE";
        }

        @Override
        public Type newInstance(List<Argument> arguments)
        {
            return new RowType(arguments.stream()
                    .map(TypeArgument.class::cast)
                    .map(argument -> new Field(argument.name(), argument.type()))
                    .toList());
        }
    }
}
