/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.drools.base.rule.constraint;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.rule.ContextEntry;
import org.kie.api.runtime.rule.FactHandle;

public interface BetaConstraint<C>
    extends
    Constraint {

    boolean isAllowedCachedLeft(C context,
                                FactHandle handle);

    boolean isAllowedCachedRight(BaseTuple tuple,
                                 C context);

    C createContext();

    // One event tested against many left tuples (a sequence step). A constraint that can read the tuple directly
    // overrides this: filling the context costs two reference stores per tuple, and nothing reads it twice.
    default boolean isAllowedLeft(C context, BaseTuple tuple, FactHandle handle, ValueResolver valueResolver) {
        // One context serves every tuple of the walk, nested deliveries included: it is refilled immediately before each test.
        ((ContextEntry) context).updateFromTuple(valueResolver, tuple);
        return isAllowedCachedLeft(context, handle);
    }

    /**
     * Clone this constraints only if it is already used by a different node, otherwise returns this
     */
    <T> T cloneIfInUse();
}
