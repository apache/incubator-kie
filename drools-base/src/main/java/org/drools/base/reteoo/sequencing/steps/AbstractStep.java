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

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.reteoo.sequencing.Sequence.FailureCause;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;

public abstract class AbstractStep implements Step {

    protected final StepFailureHandler failureHandler;

    protected AbstractStep(StepFailureHandler failureHandler) {
        this.failureHandler = failureHandler;
    }

    public void onFail(FailureCause cause, SignalProcessor source, SequenceMemory memory, ValueResolver valueResolver) {
        failureHandler.onFail(this, cause, source, memory, valueResolver);
    }

    public interface StepFailureHandler {
        void onFail(Step step, FailureCause cause, SignalProcessor source, SequenceMemory memory, ValueResolver valueResolver);
    }

    public static final class FailStackFailureHandler implements StepFailureHandler {
        private static final FailStackFailureHandler INSTANCE = new FailStackFailureHandler();

        private FailStackFailureHandler() {}

        public static FailStackFailureHandler getInstance() {
            return INSTANCE;
        }

        public void onFail(Step step, FailureCause cause, SignalProcessor source, SequenceMemory memory, ValueResolver valueResolver) {
            SequencerMemory sequencerMemory = memory.getSequencerMemory();
            sequencerMemory.getSequencer().stop(sequencerMemory, valueResolver);
        }
    }
}
