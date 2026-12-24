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
package org.kie.dmn.feel.runtime.functions;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.kie.dmn.api.feel.runtime.events.FEELEvent.Severity;
import org.kie.dmn.feel.runtime.FEELCollectionFunction;
import org.kie.dmn.feel.runtime.events.InvalidParametersEvent;
import org.kie.dmn.feel.util.NumberEvalHelper;

public class DistinctValuesFunction
        extends BaseFEELFunction implements FEELCollectionFunction {

    public static final DistinctValuesFunction INSTANCE = new DistinctValuesFunction();

    private DistinctValuesFunction() {
        super( "distinct values" );
    }

    public FEELFnResult<List<Object>> invoke(@ParameterName( "list" ) Object list) {
        if ( list == null ) {
            return FEELFnResult.ofError(new InvalidParametersEvent(Severity.ERROR, "list", "cannot be null"));
        }
        // spec requires us to return a new list
        final List<Object> result = new ArrayList<>();
        if ( list instanceof Collection ) {
            final Set<Object> seen = new HashSet<>();
            for (Object o : (Collection) list) {
                if ( seen.add( comparisonKey( o ) ) ) {
                    result.add(o);
                }
            }
        } else {
            result.add( list );
        }
        return FEELFnResult.ofResult( result );
    }

    /**
     * Numbers that are equal in FEEL, such as 100 and 100.00, share the same key.
     */
    private static Object comparisonKey(Object value) {
        BigDecimal number = value instanceof Number ? NumberEvalHelper.getBigDecimalOrNull( value ) : null;
        return number != null ? number.stripTrailingZeros() : value;
    }
}
