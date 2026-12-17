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

import org.drools.base.reteoo.sequencing.Sequence;

public class AggregatorStep extends SequenceStep {

    public AggregatorStep(Sequence childSequence, StepFailureHandler failureHandler) {
        super(childSequence, failureHandler);
        if (!childSequence.isRecordsEvents() || childSequence.getOutputSlot() < 0) {
            throw new IllegalArgumentException("The child sequence " + childSequence.getSequenceIndex() +
                                               " of an aggregator step must record events and have an output slot");
        }
    }
}
