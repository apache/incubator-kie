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

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

import javax.imageio.ImageIO;

import org.knowm.xchart.BitmapEncoder;
import org.knowm.xchart.BoxChart;
import org.knowm.xchart.CategoryChart;
import org.knowm.xchart.XYChart;
import org.knowm.xchart.XYSeries;
import org.knowm.xchart.internal.chartpart.Chart;
import org.knowm.xchart.style.AxesChartStyler;
import org.knowm.xchart.style.Styler;

public class GraphSupport {

    public static final int CHART_WIDTH = 1024;
    public static final int CHART_HEIGHT = 768;

    public static final BasicStroke DEFAULT_STROKE = new BasicStroke(1.0f);
    public static final BasicStroke FAVORITE_STROKE = new BasicStroke(2.0f);
    public static final BasicStroke DASHED_STROKE = createDashedStroke(1.0f);
    public static final BasicStroke FAVORITE_DASHED_STROKE = createDashedStroke(2.0f);

    private static final Font TITLE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 18);
    private static final int MARKER_SIZE = 6;
    private static final double MAX_CATEGORY_LABEL_WIDTH = CHART_HEIGHT * 0.35;
    private static final String ELLIPSIS = "...";
    private static final double MILLIS_ROUNDING_TOLERANCE = 1e-6;

    private static BasicStroke createDashedStroke(float width) {
        return new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1.0f, new float[] { 2.0f, 6.0f },
                0.0f);
    }

    public static XYChart createXYChart(String title,
            String xAxisTitle, NumberFormat xAxisNumberFormat,
            String yAxisTitle, NumberFormat yAxisNumberFormat,
            Locale locale) {
        XYChart chart = new XYChart(CHART_WIDTH, CHART_HEIGHT);
        chart.setTitle(title);
        chart.setXAxisTitle(xAxisTitle);
        chart.setYAxisTitle(yAxisTitle);
        applyCommonStyle(chart.getStyler(), xAxisNumberFormat, yAxisNumberFormat, locale);
        return chart;
    }

    public static CategoryChart createBarChart(String title, String xAxisTitle,
            String yAxisTitle, NumberFormat yAxisNumberFormat, Locale locale) {
        CategoryChart chart = new CategoryChart(CHART_WIDTH, CHART_HEIGHT);
        chart.setTitle(title);
        chart.setXAxisTitle(xAxisTitle);
        chart.setYAxisTitle(yAxisTitle);
        applyCommonStyle(chart.getStyler(), null, yAxisNumberFormat, locale);
        // Leave 40% of the space between the categories
        chart.getStyler().setAvailableSpaceFill(0.60);
        // Show the value of each bar just above (or below if it is negative) that bar
        chart.getStyler().setLabelsVisible(true);
        chart.getStyler().setLabelsPosition(1.05);
        return chart;
    }

    public static BoxChart createBoxChart(String title, String xAxisTitle,
            String yAxisTitle, NumberFormat yAxisNumberFormat, Locale locale) {
        BoxChart chart = new BoxChart(CHART_WIDTH, CHART_HEIGHT, Styler.ChartTheme.XChart);
        chart.setTitle(title);
        chart.setXAxisTitle(xAxisTitle);
        chart.setYAxisTitle(yAxisTitle);
        applyCommonStyle(chart.getStyler(), null, yAxisNumberFormat, locale);
        // Leave space between the boxes
        chart.getStyler().setBoxWidthFraction(0.60);
        return chart;
    }

    /**
     * Abbreviates category labels that would take too much vertical space when rotated 90 degrees,
     * preserving uniqueness across the returned list.
     */
    public static List<String> abbreviateCategoryLabels(AxesChartStyler styler, List<String> labelList) {
        Font font = styler.getAxisTickLabelsFont();
        FontRenderContext fontRenderContext = new FontRenderContext(null, true, false);
        List<String> abbreviatedList = new ArrayList<>(labelList.size());
        Set<String> usedLabelSet = new HashSet<>(labelList.size());
        for (String label : labelList) {
            String abbreviated = abbreviateLabel(font, fontRenderContext, label, MAX_CATEGORY_LABEL_WIDTH);
            String uniqueLabel = abbreviated;
            int suffix = 2;
            while (!usedLabelSet.add(uniqueLabel)) {
                uniqueLabel = abbreviated + " (" + suffix + ")";
                suffix++;
            }
            abbreviatedList.add(uniqueLabel);
        }
        return abbreviatedList;
    }

    /**
     * Builds a {@code first + separator + second} label bounded to {@link #MAX_CATEGORY_LABEL_WIDTH} pixels
     * so 90-degree rotated labels cannot crush or eliminate the plot area.
     */
    public static String abbreviatePairLabel(AxesChartStyler styler, String first, String second, String separator) {
        Font font = styler.getAxisTickLabelsFont();
        FontRenderContext fontRenderContext = new FontRenderContext(null, true, false);
        String combined = first + separator + second;
        if (measureTextWidth(font, fontRenderContext, combined) <= MAX_CATEGORY_LABEL_WIDTH) {
            return combined;
        }
        double separatorWidth = measureTextWidth(font, fontRenderContext, separator);
        double availableWidth = Math.max(0.0, MAX_CATEGORY_LABEL_WIDTH - separatorWidth);
        double firstWidth = measureTextWidth(font, fontRenderContext, first);
        double secondWidth = measureTextWidth(font, fontRenderContext, second);
        double halfWidth = availableWidth / 2.0;
        String abbreviatedFirst;
        String abbreviatedSecond;
        if (firstWidth <= halfWidth) {
            abbreviatedFirst = first;
            abbreviatedSecond = abbreviateLabel(font, fontRenderContext, second, availableWidth - firstWidth);
        } else if (secondWidth <= halfWidth) {
            abbreviatedFirst = abbreviateLabel(font, fontRenderContext, first, availableWidth - secondWidth);
            abbreviatedSecond = second;
        } else {
            abbreviatedFirst = abbreviateLabel(font, fontRenderContext, first, halfWidth);
            abbreviatedSecond = abbreviateLabel(font, fontRenderContext, second, halfWidth);
        }
        return abbreviatedFirst + separator + abbreviatedSecond;
    }

    private static String abbreviateLabel(Font font, FontRenderContext fontRenderContext,
            String label, double maxWidth) {
        if (measureTextWidth(font, fontRenderContext, label) <= maxWidth) {
            return label;
        }
        if (measureTextWidth(font, fontRenderContext, ELLIPSIS) >= maxWidth || label.length() <= ELLIPSIS.length() + 1) {
            return ELLIPSIS;
        }
        // Middle truncation preserves both the prefix and trailing disambiguators (e.g. instance number or "(favorite)")
        int low = 1;
        int high = label.length() - ELLIPSIS.length();
        String best = ELLIPSIS;
        while (low <= high) {
            int keptChars = (low + high) / 2;
            int prefixLength = (keptChars + 1) / 2;
            int suffixLength = keptChars - prefixLength;
            String candidate = label.substring(0, prefixLength) + ELLIPSIS
                    + label.substring(label.length() - suffixLength);
            if (measureTextWidth(font, fontRenderContext, candidate) <= maxWidth) {
                best = candidate;
                low = keptChars + 1;
            } else {
                high = keptChars - 1;
            }
        }
        return best;
    }

    private static double measureTextWidth(Font font, FontRenderContext fontRenderContext, String text) {
        return font.getStringBounds(text, fontRenderContext).getWidth();
    }

    /**
     * Rotates the labels of a category x-axis if they would overlap when written horizontally.
     */
    public static void rotateCrowdedXAxisLabels(AxesChartStyler styler, List<String> labelList) {
        if (labelList.isEmpty()) {
            return;
        }
        FontRenderContext fontRenderContext = new FontRenderContext(null, true, false);
        double maximumLabelWidth = 0.0;
        double maximumLabelHeight = 0.0;
        for (String label : labelList) {
            Rectangle2D labelBounds = styler.getAxisTickLabelsFont().getStringBounds(label, fontRenderContext);
            maximumLabelWidth = Math.max(maximumLabelWidth, labelBounds.getWidth());
            maximumLabelHeight = Math.max(maximumLabelHeight, labelBounds.getHeight());
        }
        // The plot uses a bit less than the width of the chart
        double widthPerLabel = (CHART_WIDTH * 0.80) / labelList.size();
        if (maximumLabelWidth + 4 > widthPerLabel) {
            // The chart skips labels that overlap, so turn them vertical if turning them diagonal is not enough
            styler.setXAxisLabelRotation(maximumLabelWidth * Math.cos(Math.toRadians(45)) > widthPerLabel ? 90 : 45);
            // The chart skips labels closer to each other than this hint, regardless of their rotation
            styler.setXAxisTickMarkSpacingHint((int) Math.ceil(maximumLabelHeight) + 4);
        } else {
            // Override XChart's 74px theme default so short labels that fit horizontally are not skipped
            styler.setXAxisTickMarkSpacingHint((int) Math.ceil(maximumLabelWidth) + 4);
        }
    }

    private static void applyCommonStyle(AxesChartStyler styler,
            NumberFormat xAxisNumberFormat, NumberFormat yAxisNumberFormat, Locale locale) {
        if (locale != null) {
            styler.setLocale(locale);
        }
        styler.setChartTitleFont(TITLE_FONT);
        styler.setLegendPosition(Styler.LegendPosition.OutsideS);
        styler.setLegendLayout(Styler.LegendLayout.Horizontal);
        styler.setMarkerSize(MARKER_SIZE);
        if (xAxisNumberFormat instanceof DecimalFormat) {
            // Use decimal pattern so XChart's AxisTickCalculator_Number enforces unique tick labels
            styler.setXAxisDecimalPattern(((DecimalFormat) xAxisNumberFormat).toPattern());
        } else if (xAxisNumberFormat != null) {
            styler.setXAxisTickLabelsFormattingFunction(createAxisTickLabelFormatter(xAxisNumberFormat));
        }
        if (yAxisNumberFormat instanceof DecimalFormat) {
            styler.setYAxisDecimalPattern(((DecimalFormat) yAxisNumberFormat).toPattern());
        } else if (yAxisNumberFormat != null) {
            styler.setYAxisTickLabelsFormattingFunction(createAxisTickLabelFormatter(yAxisNumberFormat));
        }
    }

    private static Function<Double, String> createAxisTickLabelFormatter(NumberFormat numberFormat) {
        if (numberFormat instanceof MillisecondsSpentNumberFormat) {
            return value -> {
                double doubleValue = value.doubleValue();
                double rounded = Math.rint(doubleValue);
                // MillisecondsSpentNumberFormat only formats non-negative integer milliseconds;
                // suppress negative and sub-millisecond ticks so AxisTickCalculator_Callback does not repeat labels.
                if (doubleValue < -MILLIS_ROUNDING_TOLERANCE || Math.abs(doubleValue - rounded) > MILLIS_ROUNDING_TOLERANCE) {
                    return "";
                }
                return numberFormat.format((long) rounded);
            };
        }
        return value -> numberFormat.format(value.doubleValue());
    }

    /**
     * Adds the points sorted by their x value, skipping points that are not finite.
     *
     * @return null if there are no finite points, because a chart series cannot be empty
     */
    public static XYSeries addXYSeries(XYChart chart, XYDataSeries dataSeries) {
        int itemCount = dataSeries.getItemCount();
        int finiteCount = 0;
        boolean sorted = true;
        double previousX = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < itemCount; i++) {
            double x = dataSeries.getX(i);
            double y = dataSeries.getY(i);
            if (Double.isFinite(x) && Double.isFinite(y)) {
                if (x < previousX) {
                    sorted = false;
                }
                previousX = x;
                finiteCount++;
            }
        }
        if (finiteCount == 0) {
            return null;
        }
        double[] xValues = new double[finiteCount];
        double[] yValues = new double[finiteCount];
        if (sorted) {
            int outIndex = 0;
            for (int i = 0; i < itemCount; i++) {
                double x = dataSeries.getX(i);
                double y = dataSeries.getY(i);
                if (Double.isFinite(x) && Double.isFinite(y)) {
                    xValues[outIndex] = x;
                    yValues[outIndex] = y;
                    outIndex++;
                }
            }
        } else {
            List<Integer> indexList = new ArrayList<>(finiteCount);
            for (int i = 0; i < itemCount; i++) {
                if (Double.isFinite(dataSeries.getX(i)) && Double.isFinite(dataSeries.getY(i))) {
                    indexList.add(i);
                }
            }
            indexList.sort(Comparator.comparingDouble(dataSeries::getX)); // Stable sort
            for (int i = 0; i < finiteCount; i++) {
                int index = indexList.get(i);
                xValues[i] = dataSeries.getX(index);
                yValues[i] = dataSeries.getY(index);
            }
        }
        XYSeries series = chart.addSeries(createUniqueSeriesName(chart, dataSeries.getName()), xValues, yValues);
        series.setLineStyle(DEFAULT_STROKE);
        return series;
    }

    /**
     * Adds a vertical interval from yLow to yHigh at x, skipping intervals with non-finite values.
     * Use {@link #addYIntervalSeries(XYChart, XYDataSeries)} to add such a series to a chart.
     */
    public static void addYInterval(XYDataSeries dataSeries, double x, double yLow, double yHigh) {
        if (!Double.isFinite(x) || !Double.isFinite(yLow) || !Double.isFinite(yHigh)) {
            return;
        }
        dataSeries.add(x, yLow);
        dataSeries.add(x, yHigh);
        // A NaN value breaks the line, so each interval is drawn separately
        dataSeries.add(x, Double.NaN);
    }

    /**
     * Adds a series filled by {@link #addYInterval(XYDataSeries, double, double, double)}:
     * each interval is drawn as a vertical line, with a marker on both ends.
     * Non-finite coordinates (other than the NaN line-break markers) are skipped.
     *
     * @return null if the series has no finite intervals, because a chart series cannot be empty
     */
    public static XYSeries addYIntervalSeries(XYChart chart, XYDataSeries dataSeries) {
        int itemCount = dataSeries.getItemCount();
        int validCount = 0;
        boolean hasFinitePoint = false;
        for (int i = 0; i < itemCount; i++) {
            double x = dataSeries.getX(i);
            double y = dataSeries.getY(i);
            if (Double.isFinite(x) && (Double.isFinite(y) || Double.isNaN(y))) {
                validCount++;
                if (Double.isFinite(y)) {
                    hasFinitePoint = true;
                }
            }
        }
        if (!hasFinitePoint) {
            return null;
        }
        double[] xValues = new double[validCount];
        double[] yValues = new double[validCount];
        int outIndex = 0;
        for (int i = 0; i < itemCount; i++) {
            double x = dataSeries.getX(i);
            double y = dataSeries.getY(i);
            if (Double.isFinite(x) && (Double.isFinite(y) || Double.isNaN(y))) {
                xValues[outIndex] = x;
                yValues[outIndex] = y;
                outIndex++;
            }
        }
        XYSeries series = chart.addSeries(createUniqueSeriesName(chart, dataSeries.getName()), xValues, yValues);
        series.setXYSeriesRenderStyle(XYSeries.XYSeriesRenderStyle.Line);
        series.setLineStyle(DEFAULT_STROKE);
        return series;
    }

    /**
     * Series names must be unique in a chart.
     */
    public static String createUniqueSeriesName(Chart<?, ?> chart, String name) {
        String uniqueName = name;
        int suffix = 2;
        while (chart.getSeries(uniqueName) != null) {
            uniqueName = name + " (" + suffix + ")";
            suffix++;
        }
        return uniqueName;
    }

    /**
     * @param index 0 or higher
     * @return the color the chart uses for the series with that index
     */
    public static Color getSeriesColor(Chart<?, ?> chart, int index) {
        Color[] seriesColors = chart.getStyler().getSeriesColors();
        return seriesColors[index % seriesColors.length];
    }

    /**
     * Extends the range of the axis to include zero, unless the data already crosses zero.
     * Call this after all series have been added.
     */
    public static void includeZeroInRange(XYChart chart, boolean xAxis, boolean yAxis) {
        double xMin = Double.POSITIVE_INFINITY;
        double xMax = Double.NEGATIVE_INFINITY;
        double yMin = Double.POSITIVE_INFINITY;
        double yMax = Double.NEGATIVE_INFINITY;
        for (XYSeries series : chart.getSeriesCollection()) {
            xMin = Math.min(xMin, series.getXMin());
            xMax = Math.max(xMax, series.getXMax());
            yMin = Math.min(yMin, series.getYMin());
            yMax = Math.max(yMax, series.getYMax());
        }
        if (xMin > xMax) {
            // No series
            return;
        }
        AxesChartStyler styler = chart.getStyler();
        if (xAxis && !styler.isXAxisLogarithmic()) {
            if (xMin > 0.0) {
                styler.setXAxisMin(0.0);
            } else if (xMax < 0.0) {
                styler.setXAxisMax(0.0);
            }
        }
        if (yAxis && !styler.isYAxisLogarithmic()) {
            if (yMin > 0.0) {
                styler.setYAxisMin(0.0);
            } else if (yMax < 0.0) {
                styler.setYAxisMax(0.0);
            }
        }
    }

    public static void writeChartToImageFile(Chart<?, ?> chart, File chartFile) {
        BufferedImage chartImage = BitmapEncoder.getBufferedImage(chart);
        try (OutputStream out = new FileOutputStream(chartFile)) {
            ImageIO.write(chartImage, "png", out);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed writing chartFile (" + chartFile + ").", e);
        }
    }

    private GraphSupport() {
    }

}
