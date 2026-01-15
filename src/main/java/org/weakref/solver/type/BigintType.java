package org.weakref.solver.type;

public record BigintType()
        implements Type
{
    public static final TypeConstructor CONSTRUCTOR = new PrimitiveTypeConstructor("bigint", BigintType::new);
    
//    @Override
//    public TypeConstructorDescriptor descriptor()
//    {
//        return new TypeConstructorDescriptor("bigint", false, List.of(), List.of());
//    }
}
