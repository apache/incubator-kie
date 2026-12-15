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
package org.drools.base.reteoo.sequencing.signalprocessors;

public class LogicCircuit {

    private final LogicGate[] gates;

        public LogicCircuit(LogicGate... gates) {
            if (gates.length > Long.SIZE) {
                throw new IllegalArgumentException("LogicCircuit supports at most 64 gates; got " + gates.length);
            }
            int counters = 0;
            for (LogicGate gate : gates) {
                for (ConditionalSignalCounter counter : gate.getInputCounters()) {
                    if (counter != null) {
                        counters++;
                    }
                }
                if (gate.getOutput() instanceof ConditionalSignalCounter) {
                    counters++;
                }
            }
            if (counters > Long.SIZE) {
                throw new IllegalArgumentException("LogicCircuit supports at most 64 counters; got " + counters);
            }
            for (int i = 0; i < gates.length; i++) {
                gates[i].assignMatchedBit(1L << i);
            }
            this.gates = gates;
        }

    public LogicGate[] getGates() {
        return gates;
    }

    public interface LongBiPredicate {
        boolean test(long a, long b);
    }

}
