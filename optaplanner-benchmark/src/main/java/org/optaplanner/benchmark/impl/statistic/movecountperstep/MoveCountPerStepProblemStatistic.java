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

package org.optaplanner.benchmark.impl.statistic.movecountperstep;

import java.awt.Color;
import java.io.File;
import java.text.NumberFormat;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.knowm.xchart.XYChart;
import org.knowm.xchart.XYSeries;
import org.knowm.xchart.style.markers.SeriesMarkers;
import org.optaplanner.benchmark.config.statistic.ProblemStatisticType;
import org.optaplanner.benchmark.impl.report.BenchmarkReport;
import org.optaplanner.benchmark.impl.result.ProblemBenchmarkResult;
import org.optaplanner.benchmark.impl.result.SingleBenchmarkResult;
import org.optaplanner.benchmark.impl.result.SubSingleBenchmarkResult;
import org.optaplanner.benchmark.impl.statistic.ProblemStatistic;
import org.optaplanner.benchmark.impl.statistic.SubSingleStatistic;
import org.optaplanner.benchmark.impl.statistic.common.GraphSupport;
import org.optaplanner.benchmark.impl.statistic.common.MillisecondsSpentNumberFormat;
import org.optaplanner.benchmark.impl.statistic.common.XYDataSeries;

public class MoveCountPerStepProblemStatistic extends ProblemStatistic {

    protected File graphFile = null;

    public MoveCountPerStepProblemStatistic(ProblemBenchmarkResult problemBenchmarkResult) {
        super(problemBenchmarkResult, ProblemStatisticType.MOVE_COUNT_PER_STEP);
    }

    @Override
    public SubSingleStatistic createSubSingleStatistic(SubSingleBenchmarkResult subSingleBenchmarkResult) {
        return new MoveCountPerStepSubSingleStatistic(subSingleBenchmarkResult);
    }

    /**
     * @return never null
     */
    @Override
    public List<File> getGraphFileList() {
        return Collections.singletonList(graphFile);
    }

    // ************************************************************************
    // Write methods
    // ************************************************************************

    @Override
    public void writeGraphFiles(BenchmarkReport benchmarkReport) {
        Locale locale = benchmarkReport.getLocale();
        XYChart chart = GraphSupport.createXYChart(problemBenchmarkResult.getName() + " move count per step statistic",
                "Time spent", new MillisecondsSpentNumberFormat(locale),
                "Accepted/selected moves per step", NumberFormat.getInstance(locale), locale);
        int seriesIndex = 0;
        for (SingleBenchmarkResult singleBenchmarkResult : problemBenchmarkResult.getSingleBenchmarkResultList()) {
            XYDataSeries acceptedDataSeries = new XYDataSeries(
                    singleBenchmarkResult.getSolverBenchmarkResult().getNameWithFavoriteSuffix() + " accepted");
            XYDataSeries selectedDataSeries = new XYDataSeries(
                    singleBenchmarkResult.getSolverBenchmarkResult().getNameWithFavoriteSuffix() + " selected");
            if (singleBenchmarkResult.hasAllSuccess()) {
                MoveCountPerStepSubSingleStatistic subSingleStatistic =
                        (MoveCountPerStepSubSingleStatistic) singleBenchmarkResult.getSubSingleStatistic(problemStatisticType);
                List<MoveCountPerStepStatisticPoint> list = subSingleStatistic.getPointList();
                for (MoveCountPerStepStatisticPoint point : list) {
                    long timeMillisSpent = point.getTimeMillisSpent();
                    long acceptedMoveCount = point.getAcceptedMoveCount();
                    long selectedMoveCount = point.getSelectedMoveCount();
                    acceptedDataSeries.add(timeMillisSpent, acceptedMoveCount);
                    selectedDataSeries.add(timeMillisSpent, selectedMoveCount);
                }
            }
            XYSeries acceptedSeries = GraphSupport.addXYSeries(chart, acceptedDataSeries);
            XYSeries selectedSeries = GraphSupport.addXYSeries(chart, selectedDataSeries);
            // Render both lines in the same color
            Color lineColor = GraphSupport.getSeriesColor(chart, seriesIndex);
            boolean favorite = singleBenchmarkResult.getSolverBenchmarkResult().isFavorite();
            if (acceptedSeries != null) {
                acceptedSeries.setMarker(SeriesMarkers.NONE);
                acceptedSeries.setLineColor(lineColor);
                if (favorite) {
                    // Make the favorite more obvious
                    acceptedSeries.setLineStyle(GraphSupport.FAVORITE_STROKE);
                }
            }
            if (selectedSeries != null) {
                selectedSeries.setMarker(SeriesMarkers.NONE);
                selectedSeries.setLineColor(lineColor);
                // Dashed line for selected move count
                selectedSeries.setLineStyle(favorite ? GraphSupport.FAVORITE_DASHED_STROKE : GraphSupport.DASHED_STROKE);
            }
            seriesIndex++;
        }
        GraphSupport.includeZeroInRange(chart, true, true);
        graphFile = writeChartToImageFile(chart, problemBenchmarkResult.getName() + "MoveCountPerStepStatistic");
    }

}
