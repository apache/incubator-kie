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

package org.optaplanner.benchmark.impl.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BenchmarkReportTest {

    @Test
    void reportIncludesThirdPartyLicenses(@TempDir Path directory) throws IOException {
        WebsiteResourceUtils.copyResourcesTo(directory.toFile());
        Path resources = directory.resolve("twitterbootstrap");
        assertThat(Files.readString(resources.resolve("LICENSE")))
                .contains("Apache License", "Google Code Prettify", "JS Foundation", "Bootstrap Authors",
                        "Permission is hereby granted");
        assertThat(Files.readString(resources.resolve("NOTICE"))).contains("Apache Software Foundation");
    }

    @Test
    void calculateBoxAndWhisker() {
        assertThat(BenchmarkReport.calculateBoxAndWhisker(List.of())).isNull();
        assertThat(BenchmarkReport.calculateBoxAndWhisker(Arrays.asList(null, Double.NaN, Double.POSITIVE_INFINITY)))
                .isNull();
        assertThat(BenchmarkReport.calculateBoxAndWhisker(List.of(1.0, 2.0, 3.0, 4.0, 100.0)))
                .containsExactly(1.0, 2.0, 3.0, 4.0, 4.0);
        assertThat(BenchmarkReport.calculateBoxAndWhisker(List.of(Double.MAX_VALUE, Double.MAX_VALUE)))
                .containsExactly(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE);
    }

}
