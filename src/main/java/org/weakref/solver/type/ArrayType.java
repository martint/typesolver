package org.weakref.solver.type;

import org.weakref.solver.RequireKind;

import java.util.List;

import static org.weakref.solver.Kind.TYPE;

public record ArrayType(Type elementType)
        implements Type
{
    public static TypeConstructor CONSTRUCTOR = new ArrayTypeConstructor();

    static class ArrayTypeConstructor
            extends ParametricTypeConstructor
    {
        public ArrayTypeConstructor()
        {
            super("array", List.of("@e"), List.of(new RequireKind("@e", TYPE)));
        }

        @Override
        public Type newInstance(List<Argument> arguments)
        {
            return new ArrayType(((TypeArgument) arguments.getFirst()).type());
        }
    }
}
