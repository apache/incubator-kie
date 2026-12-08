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

package org.optaplanner.benchmark.impl.statistic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.knowm.xchart.CategoryChart;
import org.knowm.xchart.XYChart;
import org.knowm.xchart.XYSeries;

class GraphSupportTest {

    @Test
    void addXYSeriesSortsAndSkipsNonFinite() {
        XYChart chart = GraphSupport.createXYChart("Title",
                "X", NumberFormat.getInstance(Locale.US),
                "Y", NumberFormat.getInstance(Locale.US), Locale.US);
        XYDataSeries dataSeries = new XYDataSeries("Solver A");
        dataSeries.add(20.0, 2.0);
        dataSeries.add(10.0, Double.POSITIVE_INFINITY);
        dataSeries.add(5.0, 1.0);
        dataSeries.add(Double.NaN, 3.0);

        XYSeries series = GraphSupport.addXYSeries(chart, dataSeries);

        assertThat(series).isNotNull();
        assertThat(series.getXData()).containsExactly(5.0, 20.0);
        assertThat(series.getYData()).containsExactly(1.0, 2.0);
    }

    @Test
    void addYIntervalSkipsNonFinite() {
        XYChart chart = GraphSupport.createXYChart("Title",
                "X", NumberFormat.getInstance(Locale.US),
                "Y", NumberFormat.getInstance(Locale.US), Locale.US);
        XYDataSeries dataSeries = new XYDataSeries("Move");
        GraphSupport.addYInterval(dataSeries, 10.0, 0.0, Double.POSITIVE_INFINITY);
        GraphSupport.addYInterval(dataSeries, 20.0, Double.NaN, Double.NaN);
        assertThat(GraphSupport.addYIntervalSeries(chart, dataSeries)).isNull();

        GraphSupport.addYInterval(dataSeries, 30.0, 0.0, 5.0);
        XYSeries series = GraphSupport.addYIntervalSeries(chart, dataSeries);
        assertThat(series).isNotNull();
        assertThat(series.getYData()).containsExactly(0.0, 5.0, Double.NaN);
    }

    @Test
    void rotateCrowdedXAxisLabelsSetsSpacingHintForShortLabels() {
        CategoryChart chart = GraphSupport.createBarChart("Title", "Data", "Score",
                NumberFormat.getInstance(Locale.US), Locale.US);
        List<String> labels = List.of("P1", "P2", "P3", "P4", "P5", "P6", "P7", "P8",
                "P9", "P10", "P11", "P12", "P13", "P14", "P15");

        GraphSupport.rotateCrowdedXAxisLabels(chart.getStyler(), labels);

        assertThat(chart.getStyler().getXAxisLabelRotation()).isEqualTo(0);
        assertThat(chart.getStyler().getXAxisTickMarkSpacingHint()).isLessThan(40);
    }

}
