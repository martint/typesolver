package org.weakref.solver;

import java.util.Map;

public record Subtype(Expression subtype, Expression supertype)
        implements Constraint
{
    @Override
    public Constraint apply(Map<String, Expression> substitutions)
    {
        return new Subtype(Expression.substitute(subtype, substitutions), Expression.substitute(supertype, substitutions));
    }
}
