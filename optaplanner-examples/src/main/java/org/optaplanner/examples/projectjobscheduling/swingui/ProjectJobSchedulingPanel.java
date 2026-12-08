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

package org.optaplanner.examples.projectjobscheduling.swingui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.knowm.xchart.XChartPanel;
import org.knowm.xchart.XYChart;
import org.knowm.xchart.XYSeries;
import org.knowm.xchart.style.Styler;
import org.knowm.xchart.style.XYStyler;
import org.knowm.xchart.style.markers.SeriesMarkers;
import org.optaplanner.examples.common.swingui.SolutionPanel;
import org.optaplanner.examples.projectjobscheduling.domain.Allocation;
import org.optaplanner.examples.projectjobscheduling.domain.Project;
import org.optaplanner.examples.projectjobscheduling.domain.Schedule;
import org.optaplanner.swing.impl.TangoColorFactory;

public class ProjectJobSchedulingPanel extends SolutionPanel<Schedule> {

    public static final String LOGO_PATH =
            "/org/optaplanner/examples/projectjobscheduling/swingui/projectJobSchedulingLogo.png";

    public ProjectJobSchedulingPanel() {
        setLayout(new BorderLayout());
    }

    @Override
    public void resetPanel(Schedule schedule) {
        removeAll();
        XChartPanel<XYChart> chartPanel = new XChartPanel<>(createChart(schedule));
        add(chartPanel, BorderLayout.CENTER);
    }

    private XYChart createChart(Schedule schedule) {
        Map<Project, List<double[]>> projectIntervalListMap = new LinkedHashMap<>(
                schedule.getProjectList().size());
        for (Project project : schedule.getProjectList()) {
            projectIntervalListMap.put(project, new ArrayList<>());
        }
        int maximumEndDate = 0;
        for (Allocation allocation : schedule.getAllocationList()) {
            int startDate = allocation.getStartDate();
            int endDate = allocation.getEndDate();
            projectIntervalListMap.get(allocation.getProject()).add(
                    new double[] { allocation.getId(), startDate, endDate });
            maximumEndDate = Math.max(maximumEndDate, endDate);
        }
        // Each job is a horizontal line from its start date to its end date.
        // The y-axis cannot be inverted, so the job is negated to show the first job at the top.
        // Match JFreeChart ChartPanel's default size so SolutionPanel tracks the 800x600 viewport without scrollbars.
        XYChart chart = new XYChart(680, 420);
        chart.setTitle("Project Job Scheduling");
        chart.setXAxisTitle("Day (start to end date)");
        chart.setYAxisTitle("Job");
        XYStyler styler = chart.getStyler();
        styler.setLegendPosition(Styler.LegendPosition.OutsideS);
        styler.setLegendLayout(Styler.LegendLayout.Horizontal);
        styler.setXAxisMin(-0.5);
        styler.setXAxisMax(maximumEndDate + 0.5);
        styler.setYAxisMin(-(schedule.getAllocationList().size() - 0.5));
        styler.setYAxisMax(0.5);
        // Integer job labels, without the minus sign: the negative subpattern must differ from the positive one
        styler.setYAxisDecimalPattern("#;#' '");
        styler.setPlotGridLinesColor(TangoColorFactory.ALUMINIUM_5);
        TangoColorFactory tangoColorFactory = new TangoColorFactory();
        for (Map.Entry<Project, List<double[]>> entry : projectIntervalListMap.entrySet()) {
            Project project = entry.getKey();
            Color color = tangoColorFactory.pickColor(project);
            List<double[]> intervalList = entry.getValue();
            if (intervalList.isEmpty()) {
                // A series cannot be empty
                continue;
            }
            double[] xData = new double[intervalList.size() * 3];
            double[] yData = new double[intervalList.size() * 3];
            int i = 0;
            for (double[] interval : intervalList) {
                double job = -interval[0];
                xData[i] = interval[1];
                yData[i] = job;
                xData[i + 1] = interval[2];
                yData[i + 1] = job;
                // A NaN value breaks the line, so each job is drawn separately
                xData[i + 2] = interval[2];
                yData[i + 2] = Double.NaN;
                i += 3;
            }
            XYSeries series = chart.addSeries(project.getLabel(), xData, yData);
            series.setXYSeriesRenderStyle(XYSeries.XYSeriesRenderStyle.Line);
            series.setMarker(SeriesMarkers.NONE);
            series.setLineStyle(new BasicStroke(3.0f));
            series.setLineColor(color);
        }
        return chart;
    }

}
