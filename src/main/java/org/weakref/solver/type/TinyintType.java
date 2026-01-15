package org.weakref.solver.type;

public record TinyintType()
        implements Type
{
    public static final TypeConstructor CONSTRUCTOR = new PrimitiveTypeConstructor("tinyint", BigintType::new);
    
//    @Override
//    public TypeConstructorDescriptor descriptor()
//    {
//        return new TypeConstructorDescriptor("tinyint", false, List.of(), List.of());
//    }
}
