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
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.FailureCause;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.steps.AbstractStep.FailStackFailureHandler;
import org.drools.base.reteoo.sequencing.steps.AbstractStep.StepFailureHandler;

public interface Step {
    void activate(SequenceMemory memory, ValueResolver valueResolver);

    void deactivate(SequenceMemory memory, ValueResolver valueResolver);

    void onFail(FailureCause cause, SignalProcessor source, SequenceMemory memory, ValueResolver valueResolver);

    static StepFactory of(LogicCircuit circuit) {
        return new StepFactory(StepFactoryType.LOGIC_CIRCUIT, circuit, null, null, FailStackFailureHandler.getInstance());
    }

    static StepFactory of(Sequence sequence) {
        return new StepFactory(StepFactoryType.SEQUENCE, null, sequence, null, FailStackFailureHandler.getInstance());
    }

    static StepFactory of(Consumer<SequenceMemory> action) {
        return new StepFactory(StepFactoryType.ACTION, null, null, action, FailStackFailureHandler.getInstance());
    }

    static StepFactory aggregate(Sequence child) {
        return new StepFactory(StepFactoryType.AGGREGATOR, null, child, null, FailStackFailureHandler.getInstance());
    }

    enum StepFactoryType { LOGIC_CIRCUIT, SEQUENCE, ACTION, AGGREGATOR }

    class StepFactory {
        private final StepFactoryType          type;
        private final LogicCircuit             circuit;
        private final Sequence                 sequence;
        private final Consumer<SequenceMemory> action;
        private final StepFailureHandler       failureHandler;

        StepFactory(StepFactoryType type, LogicCircuit circuit, Sequence sequence, Consumer<SequenceMemory> action, StepFailureHandler failureHandler) {
            this.type           = type;
            this.circuit        = circuit;
            this.sequence       = sequence;
            this.action         = action;
            this.failureHandler = failureHandler;
        }

        public StepFactoryType getType() {
            return type;
        }

        public LogicCircuit getCircuit() {
            return circuit;
        }

        public Sequence getSequence() {
            return sequence;
        }

        public StepFactory onFail(StepFailureHandler handler) {
            if (handler == null) {
                throw new IllegalArgumentException("A step's failure handler cannot be null");
            }
            return new StepFactory(type, circuit, sequence, action, handler);
        }

        public Step createStep() {
            switch (type) {
                case LOGIC_CIRCUIT:
                    return new LogicCircuitStep(circuit, failureHandler);
                case SEQUENCE:
                    return new SequenceStep(sequence, failureHandler);
                case ACTION:
                    return new ActionStep(action, failureHandler);
                case AGGREGATOR:
                    return new AggregatorStep(sequence, failureHandler);
                default:
                    throw new IllegalArgumentException("Unsupported step type: " + type);
            }
        }
    }

}
