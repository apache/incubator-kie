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

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;

/**
 * Output processor for the absence leaf gate inside a folded composite step.
 */
public class VetoSignalProcessor extends SignalProcessor {

    private static final VetoSignalProcessor INSTANCE = new VetoSignalProcessor();

    private VetoSignalProcessor() {}

    public static VetoSignalProcessor get() {
        return INSTANCE;
    }

    @Override
    public void consume(SequenceMemory memory, ValueResolver valueResolver) {
        memory.getSequence().restart(memory, valueResolver);
    }

    @Override
    public void consume(int signalBitIndex, SequenceMemory memory, ValueResolver valueResolver) {
        throw new UnsupportedOperationException(
                "VetoSignalProcessor does not support parent-bit consumption; use consume(SequenceMemory, ValueResolver)");
    }

    @Override
    protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
        // No state to reset.
    }
}
