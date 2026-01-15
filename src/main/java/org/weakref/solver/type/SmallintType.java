package org.weakref.solver.type;

public record SmallintType()
        implements Type
{
    public static final TypeConstructor CONSTRUCTOR = new PrimitiveTypeConstructor("smallint", BigintType::new);
    
//    @Override
//    public TypeConstructorDescriptor descriptor()
//    {
//        return new TypeConstructorDescriptor("smallint", false, List.of(), List.of());
//    }
}
