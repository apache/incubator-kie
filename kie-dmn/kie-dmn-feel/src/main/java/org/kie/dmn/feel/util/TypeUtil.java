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
package org.kie.dmn.feel.util;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.ChronoPeriod;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalQueries;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.kie.dmn.feel.lang.types.impl.ComparablePeriod;
import org.kie.dmn.feel.runtime.Range;
import org.kie.dmn.feel.runtime.custom.FormattedZonedDateTime;
import org.kie.dmn.feel.runtime.custom.ZoneTime;
import org.kie.dmn.feel.runtime.functions.DateAndTimeFunction;
import org.kie.dmn.feel.runtime.functions.DateFunction;
import org.kie.dmn.feel.runtime.functions.TimeFunction;
import org.kie.dmn.feel.runtime.impl.UndefinedValueComparable;

import static org.kie.dmn.feel.lang.ast.UnaryTestNode.UnaryOperator.GT;
import static org.kie.dmn.feel.lang.ast.UnaryTestNode.UnaryOperator.GTE;
import static org.kie.dmn.feel.lang.ast.UnaryTestNode.UnaryOperator.LT;
import static org.kie.dmn.feel.lang.ast.UnaryTestNode.UnaryOperator.LTE;

public final class TypeUtil {

    private static final long SECONDS_IN_A_MINUTE = 60;
    private static final long SECONDS_IN_AN_HOUR = 60 * SECONDS_IN_A_MINUTE;
    private static final long SECONDS_IN_A_DAY = 24 * SECONDS_IN_AN_HOUR;
    private static final long NANOSECONDS_PER_SECOND = 1000000000;
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    public static boolean isCollectionTypeHomogenous(final Collection collection) {
        if (collection.isEmpty()) {
            return true;
        } else {
            return isCollectionTypeHomogenous(collection, collection.iterator().next().getClass());
        }
    }

    public static boolean isCollectionTypeHomogenous(final Collection collection, final Class expectedType) {
        for (final Object object : collection) {
            if (object == null) {
                continue;
            } else if (!expectedType.isAssignableFrom(object.getClass())) {
                return false;
            }
        }
        return true;
    }

    public static String formatValue(final Object val, final boolean wrapForCodeUsage) {
        if (val instanceof String) {
            return formatString(val.toString(), wrapForCodeUsage);
        } else if (val instanceof LocalDate) {
            return formatDate((LocalDate) val, wrapForCodeUsage);
        } else if (val instanceof LocalTime || val instanceof OffsetTime) {
            return formatTimeString(TimeFunction.FEEL_TIME.format((TemporalAccessor) val), wrapForCodeUsage);
        } else if (val instanceof ZoneTime zoneTime) {
            return formatTimeString(zoneTime.format(), wrapForCodeUsage);
        } else if (val instanceof LocalDateTime || val instanceof OffsetDateTime) {
            return formatDateTimeString(DateAndTimeFunction.FEEL_DATE_TIME.format((TemporalAccessor) val),
                                        wrapForCodeUsage);
        } else if (val instanceof FormattedZonedDateTime) {
            return formatDateTimeString(val.toString(), wrapForCodeUsage);
        } else if (val instanceof ZonedDateTime) {
            TemporalAccessor ta = (TemporalAccessor) val;
            ZoneId zone = ta.query(TemporalQueries.zone());
            if (!(zone instanceof ZoneOffset)) {
                // it is a ZoneRegion
                return formatDateTimeString(DateAndTimeFunction.REGION_DATETIME_FORMATTER.format((TemporalAccessor) val), wrapForCodeUsage);
            } else {
                return formatDateTimeString(DateAndTimeFunction.FEEL_DATE_TIME.format((TemporalAccessor) val),
                                            wrapForCodeUsage);
            }
        } else if (val instanceof Duration) {
            return formatDuration((Duration) val, wrapForCodeUsage);
        } else if (val instanceof ChronoPeriod) {
            return formatPeriod((ChronoPeriod) val, wrapForCodeUsage);
        } else if (val instanceof TemporalAccessor) {
            TemporalAccessor ta = (TemporalAccessor) val;
            if (ta.query(TemporalQueries.localDate()) == null && ta.query(TemporalQueries.localTime()) != null && ta.query(TemporalQueries.zoneId()) != null) {
                return formatTimeString(TimeFunction.FEEL_TIME.format((TemporalAccessor) val), wrapForCodeUsage);
            } else {
                return String.valueOf(val);
            }
        } else if (val instanceof List) {
            return formatList((List) val, wrapForCodeUsage);
        } else if (val instanceof Range) {
            return formatRange((Range) val, wrapForCodeUsage);
        } else if (val instanceof Map) {
            return formatContext((Map) val, wrapForCodeUsage);
        } else {
            return String.valueOf(val);
        }
    }

    public static String formatDateTimeString(final String dateTimeString, final boolean wrapForCodeUsage) {
        if (wrapForCodeUsage) {
            return "date and time( \"" + dateTimeString + "\" )";
        } else {
            return dateTimeString;
        }
    }

    public static String formatTimeString(final String timeString, final boolean wrapForCodeUsage) {
        if (wrapForCodeUsage) {
            return "time( \"" + timeString + "\" )";
        } else {
            return timeString;
        }
    }

    public static String formatDate(final LocalDate date, final boolean wrapForCodeUsage) {
        if (wrapForCodeUsage) {
            return "date( \"" + DateFunction.FEEL_DATE.format(date) + "\" )";
        } else {
            return DateFunction.FEEL_DATE.format(date);
        }
    }

    public static String formatString(final String value, final boolean wrapForCodeUsage) {
        if (wrapForCodeUsage) {
            return "\"" + escapeForFeelStringLiteral(value) + "\"";
        } else {
            return value;
        }
    }

    /**
     * Escapes backslashes, double quotes and control characters so that the value can be embedded
     * between double quotes in FEEL code and decoded back to the original value.
     */
    private static String escapeForFeelStringLiteral(final String value) {
        int firstToEscape = 0;
        while (firstToEscape < value.length() && !needsEscaping(value.charAt(firstToEscape))) {
            firstToEscape++;
        }
        if (firstToEscape == value.length()) {
            return value; // fast path: nothing to escape, no allocation
        }
        final StringBuilder sb = new StringBuilder(value.length() + 8);
        sb.append(value, 0, firstToEscape);
        for (int i = firstToEscape; i < value.length(); i++) {
            final char c = value.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\b' -> sb.append("\\b");
                case '\t' -> sb.append("\\t");
                case '\n' -> sb.append("\\n");
                case '\f' -> sb.append("\\f");
                case '\r' -> sb.append("\\r");
                default -> {
                    if (isControlCharacter(c)) {
                        // remaining control characters are written as backslash-u-0-0 plus two hex digits (always < 0x80):
                        // c >> 4 is the high nibble (first hex digit), c & 0xF is the low nibble (second one)
                        sb.append("\\u00").append(HEX_DIGITS[c >> 4]).append(HEX_DIGITS[c & 0xF]);
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static boolean needsEscaping(final char c) {
        // backslash and double quote would break the string literal
        return c == '\\' || c == '"' || isControlCharacter(c);
    }

    private static boolean isControlCharacter(final char c) {
        // below 0x20 are the ASCII control characters (newline, tab, ...) and 0x7f is DEL
        return c < 0x20 || c == 0x7f;
    }

    /**
     * Context keys made only of letters, digits, underscores and single inner spaces are emitted as plain FEEL
     * names; any other key is emitted as an escaped, quoted string key.
     */
    private static boolean isPlainContextKey(final String key) {
        if (key.isEmpty() || key.charAt(0) == ' ' || key.charAt(key.length() - 1) == ' ') {
            return false;
        }
        boolean previousSpace = false;
        for (int i = 0; i < key.length(); i++) {
            final char c = key.charAt(i);
            final boolean space = c == ' ';
            if (space && previousSpace) {
                return false;
            }
            if (!space && c != '_' && !Character.isLetterOrDigit(c)) {
                return false;
            }
            previousSpace = space;
        }
        return !Character.isDigit(key.charAt(0));
    }

    public static String formatList(final List list, final boolean wrapDateTimeValuesInFunctions) {
        final StringBuilder sb = new StringBuilder();
        sb.append("[ ");
        int count = 0;
        for (final Object val : list) {
            if (count > 0) {
                sb.append(", ");
            }
            sb.append(formatValue(val, wrapDateTimeValuesInFunctions));
            count++;
        }
        if (!list.isEmpty()) {
            sb.append(" ");
        }
        sb.append("]");
        return sb.toString();
    }

    public static String formatContext(final Map context, final boolean wrapForCodeUsage) {
        final StringBuilder sb = new StringBuilder();
        sb.append("{ ");
        int count = 0;
        for (final Map.Entry<Object, Object> val : (Set<Map.Entry<Object, Object>>) context.entrySet()) {
            if (count > 0) {
                sb.append(", ");
            }
            final String key = String.valueOf(val.getKey());
            if (!wrapForCodeUsage || isPlainContextKey(key)) {
                sb.append(key);
            } else {
                sb.append('"').append(escapeForFeelStringLiteral(key)).append('"');
            }
            sb.append(" : ");
            sb.append(formatValue(val.getValue(), wrapForCodeUsage));
            count++;
        }
        if (!context.isEmpty()) {
            sb.append(" ");
        }
        sb.append("}");
        return sb.toString();
    }

    public static String formatRange(final Range val, final boolean wrapDateTimeValuesInFunctions) {
        final StringBuilder sb = new StringBuilder();
        if (val.isWithUndefined()) {
            sb.append("( ");
            if (val.getLowEndPoint() instanceof UndefinedValueComparable) {
                if (val.getHighBoundary() == Range.RangeBoundary.OPEN) {
                    sb.append(LT.symbol);
                } else {
                    sb.append(LTE.symbol);
                }
                sb.append(" ");
                sb.append(formatValue(val.getHighEndPoint(), wrapDateTimeValuesInFunctions));
            } else if (val.getHighEndPoint() instanceof UndefinedValueComparable) {
                if (val.getLowBoundary() == Range.RangeBoundary.OPEN) {
                    sb.append(GT.symbol);
                } else {
                    sb.append(GTE.symbol);
                }
                sb.append(" ");
                sb.append(formatValue(val.getLowEndPoint(), wrapDateTimeValuesInFunctions));
            }
            sb.append(" )");
        } else {
            sb.append(val.getLowBoundary() == Range.RangeBoundary.OPEN ? "( " : "[ ");
            sb.append(formatValue(val.getLowEndPoint(), wrapDateTimeValuesInFunctions));
            sb.append(" .. ");
            sb.append(formatValue(val.getHighEndPoint(), wrapDateTimeValuesInFunctions));
            sb.append(val.getHighBoundary() == Range.RangeBoundary.OPEN ? " )" : " ]");
        }
        return sb.toString();
    }

    public static String formatPeriod(final ChronoPeriod period, final boolean wrapInDurationFunction) {
        final long totalMonths = ComparablePeriod.toTotalMonths(period);
        if (totalMonths == 0) {
            if (wrapInDurationFunction) {
                return "duration( \"P0M\" )";
            } else {
                return "P0M";
            }
        }
        final StringBuilder sb = new StringBuilder();
        if (wrapInDurationFunction) {
            sb.append("duration( \"");
        }
        if (totalMonths < 0) {
            sb.append("-P");
        } else {
            sb.append('P');
        }

        final long years = Math.abs(totalMonths / 12);
        if (years != 0) {
            sb.append(years).append('Y');
        }

        final long months = Math.abs(totalMonths % 12);
        if (months != 0) {
            sb.append(months).append('M');
        }

        if (wrapInDurationFunction) {
            sb.append("\" )");
        }

        return sb.toString();
    }

    public static String formatDuration(final Duration duration, final boolean wrapInDurationFunction) {
        if (duration.getSeconds() == 0 && duration.getNano() == 0) {
            if (wrapInDurationFunction) {
                return "duration( \"PT0S\" )";
            } else {
                return "PT0S";
            }
        }
        final long days = duration.getSeconds() / SECONDS_IN_A_DAY;
        final long hours = (duration.getSeconds() % SECONDS_IN_A_DAY) / SECONDS_IN_AN_HOUR;
        final long minutes = (duration.getSeconds() % SECONDS_IN_AN_HOUR) / SECONDS_IN_A_MINUTE;
        final long seconds = duration.getSeconds() % SECONDS_IN_A_MINUTE;

        final StringBuilder sb = new StringBuilder();
        if (wrapInDurationFunction) {
            sb.append("duration( \"");
        }
        if (duration.isNegative()) {
            sb.append("-");
        }
        sb.append("P");
        if (days != 0) {
            appendToDurationString(sb, days, "D");
        }
        if (hours != 0 || minutes != 0 || seconds != 0 || duration.getNano() != 0) {
            sb.append("T");
            if (hours != 0) {
                appendToDurationString(sb, hours, "H");
            }
            if (minutes != 0) {
                appendToDurationString(sb, minutes, "M");
            }
            if (seconds != 0 || duration.getNano() != 0) {
                appendSecondsToDurationString(sb, seconds, duration.getNano());
            }
        }
        if (wrapInDurationFunction) {
            sb.append("\" )");
        }
        return sb.toString();
    }

    private static void appendToDurationString(final StringBuilder sb, final long days, final String timeSegmentChar) {
        sb.append(Math.abs(days));
        sb.append(timeSegmentChar);
    }

    private static void appendSecondsToDurationString(final StringBuilder sb, final long seconds,
                                                      final long nanoseconds) {
        if (seconds < 0 && nanoseconds > 0) {
            if (seconds == -1) {
                sb.append("0");
            } else {
                sb.append(Math.abs(seconds + 1));
            }
        } else {
            sb.append(Math.abs(seconds));
        }
        if (nanoseconds > 0) {
            final int pos = sb.length();
            if (seconds < 0) {
                sb.append(2 * NANOSECONDS_PER_SECOND - nanoseconds);
            } else {
                sb.append(nanoseconds + NANOSECONDS_PER_SECOND);
            }
            eliminateTrailingZeros(sb);
            sb.setCharAt(pos, '.');
        }
        sb.append('S');
    }

    private static void eliminateTrailingZeros(final StringBuilder sb) {
        while (sb.charAt(sb.length() - 1) == '0') {
            // eliminates trailing zeros in the nanoseconds
            sb.setLength(sb.length() - 1);
        }
    }

    private TypeUtil() {
        // Not allowed for util classes.
    }
}
