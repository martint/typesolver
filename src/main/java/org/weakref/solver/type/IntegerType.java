package org.weakref.solver.type;

public record IntegerType()
        implements Type
{
    public static final TypeConstructor CONSTRUCTOR = new PrimitiveTypeConstructor("integer", BigintType::new);
    
//    @Override
//    public TypeConstructorDescriptor descriptor()
//    {
//        return new TypeConstructorDescriptor("integer", false, List.of(), List.of());
//    }
}
