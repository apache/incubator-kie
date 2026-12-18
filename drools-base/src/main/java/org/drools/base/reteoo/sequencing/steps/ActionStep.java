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
package org.drools.base.reteoo.sequencing.steps;

import java.util.function.Consumer;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;

public class ActionStep extends AbstractStep {
    private final Consumer<SequenceMemory> action;

    public ActionStep(Consumer<SequenceMemory> action, StepFailureHandler failureHandler) {
        super(failureHandler);
        this.action = action;
    }

    public void activate(SequenceMemory memory, ValueResolver valueResolver) {
        int stepEpoch = memory.getStepEpoch();
        int runEpoch = memory.getRunEpoch();
        action.accept(memory);
        if (memory.getStepEpoch() != stepEpoch || memory.getRunEpoch() != runEpoch) {
            return;
        }
        memory.getSequence().next(memory, valueResolver);
    }

    public void deactivate(SequenceMemory memory, ValueResolver valueResolver) {
    }
}
