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
package org.kie.dmn.validation.dtanalysis;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.kie.dmn.api.core.DMNMessage;
import org.kie.dmn.feel.runtime.Range.RangeBoundary;
import org.kie.dmn.validation.dtanalysis.model.Bound;
import org.kie.dmn.validation.dtanalysis.model.DTAnalysis;
import org.kie.dmn.validation.dtanalysis.model.Hyperrectangle;
import org.kie.dmn.validation.dtanalysis.model.Interval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kie.dmn.validation.DMNValidator.Validation.ANALYZE_DECISION_TABLE;

class NoGapsSparseNumericDomainTest extends AbstractDTAnalysisTest {

    @Test
    void noGapsOnSparseNumericDomain() {
        DTAnalysis analysis = analyse("_refund_dt");
        assertThat(analysis.getGaps()).hasSize(0);
        assertThat(analysis.getOverlaps()).hasSize(0);
    }

    @Test
    void gapOnDenseNumericDomain() {
        // same rules as above, but on 0, 1, 2, 3, 4 the value 1 matches no rule
        DTAnalysis analysis = analyse("_dense_dt");
        assertThat(analysis.getGaps()).hasSize(1);

        @SuppressWarnings({"unchecked", "rawtypes"})
        Hyperrectangle gap = new Hyperrectangle(1,
                                                List.of(Interval.newFromBounds(new Bound(new BigDecimal("1"),
                                                                                         RangeBoundary.CLOSED,
                                                                                         null),
                                                                               new Bound(new BigDecimal("2"),
                                                                                         RangeBoundary.OPEN,
                                                                                         null))));
        assertThat(analysis.getGaps()).containsExactly(gap);
        assertThat(analysis.getOverlaps()).hasSize(0);
    }

    @Test
    void noOverlapsOnSparseNumericDomain() {
        DTAnalysis analysis = analyse("_overlap_dt");
        assertThat(analysis.getGaps()).hasSize(0);
        assertThat(analysis.getOverlaps()).hasSize(0);
    }

    @Test
    void rangeOnSparseNumericDomain() {
        DTAnalysis analysis = analyse("_range_dt");
        assertThat(analysis.getGaps()).hasSize(0);
        assertThat(analysis.getOverlaps()).hasSize(0);
    }

    @Test
    void negatedEntryOnSparseNumericDomain() {
        DTAnalysis analysis = analyse("_not_dt");
        assertThat(analysis.getGaps()).hasSize(0);
        assertThat(analysis.getOverlaps()).hasSize(0);
    }

    private DTAnalysis analyse(String decisionTableId) {
        List<DMNMessage> validate = validator.validate(getReader("NoGapsSparseNumericDomain.dmn"), ANALYZE_DECISION_TABLE);

        DTAnalysis analysis = getAnalysis(validate, decisionTableId);
        assertThat(analysis.isError()).isFalse();
        return analysis;
    }
}
