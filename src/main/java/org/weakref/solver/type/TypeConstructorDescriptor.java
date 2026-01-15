/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.weakref.solver.type;

import org.weakref.solver.Constraint;

import java.util.List;

public record TypeConstructorDescriptor(String name, boolean variadic, List<String> arguments, List<Constraint> constraints)
{
    public TypeConstructorDescriptor(
            String name,
            boolean variadic,
            List<String> arguments,
            List<Constraint> constraints)
    {
        this.name = name;
        this.variadic = variadic;
        for (String placeholder : arguments) {
            if (!placeholder.startsWith("@")) {
                throw new IllegalArgumentException("Placeholder must start with '@': " + placeholder);
            }
        }
        this.arguments = List.copyOf(arguments);
        this.constraints = List.copyOf(constraints);
    }
}
