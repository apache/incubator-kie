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
package org.kie.dmn.model.api.dmndi;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class AlignmentKindTest {

    @Test
    void fromValue() {
        assertThat(AlignmentKind.fromValue("start")).isEqualTo(AlignmentKind.START).hasFieldOrPropertyWithValue("value", "start");
        assertThat(AlignmentKind.fromValue("START")).isEqualTo(AlignmentKind.START);
        assertThat(AlignmentKind.fromValue("Start")).isEqualTo(AlignmentKind.START);
        assertThat(AlignmentKind.fromValue("end")).isEqualTo(AlignmentKind.END);
        assertThat(AlignmentKind.fromValue("END")).isEqualTo(AlignmentKind.END);
        assertThat(AlignmentKind.fromValue("End")).isEqualTo(AlignmentKind.END);
        assertThat(AlignmentKind.fromValue("center")).isEqualTo(AlignmentKind.CENTER);
        assertThat(AlignmentKind.fromValue("CENTER")).isEqualTo(AlignmentKind.CENTER);
        assertThat(AlignmentKind.fromValue("Center")).isEqualTo(AlignmentKind.CENTER);
        assertThatIllegalArgumentException().isThrownBy(() -> AlignmentKind.fromValue("asd"));
    }

}
