package org.weakref.solver.type;

import org.weakref.solver.RequireKind;

import java.util.List;

import static org.weakref.solver.Kind.NUMBER;

public record VarcharType(long length)
        implements Type
{
    public static TypeConstructor CONSTRUCTOR = new VarcharTypeConstructor();

    static class VarcharTypeConstructor
            extends ParametricTypeConstructor
    {
        public VarcharTypeConstructor()
        {
            super(
                    "varchar",
                    List.of("@n"),
                    List.of(new RequireKind("@n", NUMBER)));
        }

        @Override
        public Type newInstance(List<Argument> arguments)
        {
            return new VarcharType(((NumericArgument) arguments.getFirst()).value());
        }
    }

//    @Override
//    public TypeConstructorDescriptor descriptor()
//    {
//        return new TypeConstructorDescriptor(
//                "varchar",
//                false,
//                List.of("@n"),
//                List.of(new Numeric("@n")));
//    }
}
