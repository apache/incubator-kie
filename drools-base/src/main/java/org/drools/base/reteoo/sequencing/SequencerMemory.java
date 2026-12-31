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
package org.drools.base.reteoo.sequencing;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.BaseTuple;
import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.util.CircularArrayList;

public interface SequencerMemory {
    BaseTuple getLeftTuple();

    CircularArrayList<Object> getData();

    Sequencer getSequencer();

    void pushSequence(SequenceMemory sequenceMemory);

    SequenceMemory popSequence();

    SequenceMemory getCurrentSequence();

    int getStackDepth();

    void clearStack();

    SequenceMemory getParentSequence(SequenceMemory child);

    SequenceMemory getOrCreateSequenceMemory(Sequence sequence, CircularArrayList<Object> newData);

    SequenceMemory getSequenceMemory(Sequence sequence);

    /**
     * False once the node memory this belongs to has been reset. A timer action that was queued before the
     * reset checks this and does nothing.
     */
    boolean isValid();

    void match(ValueResolver valueResolver);

    DynamicFilter getActiveDynamicFilter(int filterIndex);

    /**
     * A new stamp for an adapter registered now; every call returns a higher one. An event whose delivery has
     * begun does not reach an adapter stamped since.
     */
    long getRegistrationStamp();
}
