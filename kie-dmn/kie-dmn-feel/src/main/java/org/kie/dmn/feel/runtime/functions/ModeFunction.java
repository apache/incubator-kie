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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.kie.dmn.api.feel.runtime.events.FEELEvent;
import org.kie.dmn.api.feel.runtime.events.FEELEvent.Severity;
import org.kie.dmn.feel.runtime.FEELCollectionFunction;
import org.kie.dmn.feel.runtime.events.InvalidParametersEvent;
import org.kie.dmn.feel.util.NumberEvalHelper;

public class ModeFunction
        extends BaseFEELFunction implements FEELCollectionFunction {
    public static final ModeFunction INSTANCE = new ModeFunction();

    private ModeFunction() {
        super("mode");
    }

    public FEELFnResult<Object> invoke(@ParameterName("list") List<?> list) {
        if (list == null) {
            return FEELFnResult.ofError(new InvalidParametersEvent(Severity.ERROR, "list", "cannot be null"));
        }
        if (list.isEmpty()) {
            return FEELFnResult.ofResult( Collections.emptyList() );
        }

        Map<Object, Integer> frequencies = new HashMap<>();
        Map<Object, BigDecimal> firstNumbers = new HashMap<>();
        int maxFreq = 0;
        for (Object item : list) {
            BigDecimal value = Objects.requireNonNull(NumberEvalHelper.getBigDecimalOrNull(item));
            Object key = NumberEvalHelper.normalizeNumbers(value);
            firstNumbers.putIfAbsent(key, value);
            maxFreq = Math.max(maxFreq, frequencies.merge(key, 1, Integer::sum));
        }

        final int maxF = maxFreq;
        List<BigDecimal> mostFrequents = frequencies.entrySet().stream()
                                       .filter(kv -> kv.getValue() == maxF)
                                       .map(kv -> firstNumbers.get(kv.getKey()))
                                       .collect(Collectors.toList());

        return FEELFnResult.ofResult(mostFrequents.stream().sorted().collect(Collectors.toList()));
    }

    public FEELFnResult<Object> invoke(@ParameterName("n") Object[] list) {
        if ( list == null ) {
            // Arrays.asList does not accept null as parameter
            return FEELFnResult.ofError( new InvalidParametersEvent( FEELEvent.Severity.ERROR, "n", "the single value list cannot be null" ) );
        }

        return invoke( Arrays.asList( list ) );
    }

    @Override
    public List feelDialectAdaptedInputList(List toAdapt) {
        return  toAdapt.stream().filter(element -> (element instanceof Number)).toList();
    }
}
