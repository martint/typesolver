package org.weakref.solver.type;

import org.weakref.solver.RequireComparable;
import org.weakref.solver.RequireKind;

import java.util.List;

import static org.weakref.solver.Kind.TYPE;

public record MapType(Type keyType, Type valueType)
        implements Type
{
    public static TypeConstructor CONSTRUCTOR = new MapTypeConstructor();

    static class MapTypeConstructor
            extends ParametricTypeConstructor
    {
        public MapTypeConstructor()
        {
            super(
                    "map",
                    List.of("@k", "@v"),
                    List.of(
                            new RequireComparable("@k"),
                            new RequireKind("@v", TYPE)));
        }

        @Override
        public Type newInstance(List<Argument> arguments)
        {
            return new MapType(
                    ((TypeArgument) arguments.get(0)).type(),
                    ((TypeArgument) arguments.get(1)).type());
        }
    }
}
