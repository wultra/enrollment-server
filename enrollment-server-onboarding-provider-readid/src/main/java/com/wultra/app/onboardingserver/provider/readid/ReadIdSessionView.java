/*
 * PowerAuth Enrollment Server
 * Copyright (C) 2026 Wultra s.r.o.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.wultra.app.onboardingserver.provider.readid;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Read-only typed access to a ReadID session JSON. Missing or {@code null} nodes are returned as {@code null}.
 * The session contains personal data, therefore {@link #toString()} prints only the session ID.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
public final class ReadIdSessionView {

    private static final String DATAGROUP_PREFIX = "EF_DG";

    private final JsonNode root;

    /**
     * Wraps the parsed session JSON.
     *
     * @param root session JSON tree
     */
    public ReadIdSessionView(final JsonNode root) {
        this.root = Objects.requireNonNull(root, "root must not be null");
    }

    /**
     * @return session ID or {@code null}
     */
    public String sessionId() {
        return text("/sessionId");
    }

    /**
     * Returns a string value at the JSON pointer.
     *
     * @param pointer JSON pointer
     * @return string value or {@code null} when missing or not a string
     */
    public String text(final String pointer) {
        final JsonNode node = root.at(pointer);
        return node.isString() ? node.asString() : null;
    }

    /**
     * Returns the raw node at the JSON pointer.
     *
     * @param pointer JSON pointer
     * @return node or {@code null} when missing or {@code null}
     */
    public JsonNode node(final String pointer) {
        final JsonNode node = root.at(pointer);
        return node.isMissingNode() || node.isNull() ? null : node;
    }

    /**
     * Returns an ISO-8601 timestamp at the JSON pointer.
     *
     * @param pointer JSON pointer
     * @return instant or {@code null} when missing or unparseable
     */
    public Instant instant(final String pointer) {
        final String value = text(pointer);
        if (value == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Returns a date at the JSON pointer parsed strictly with the given pattern.
     *
     * @param pointer JSON pointer
     * @param pattern date pattern, for example {@code dd.MM.uuuu}
     * @return date or {@code null} when missing or invalid
     */
    public LocalDate date(final String pointer, final String pattern) {
        final String value = text(pointer);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value, DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Returns an array of integers at the JSON pointer.
     *
     * @param pointer JSON pointer
     * @return integers; empty when missing, non-integer items are skipped
     */
    public List<Integer> ints(final String pointer) {
        final List<Integer> result = new ArrayList<>();
        for (final JsonNode item : elements(pointer)) {
            if (item.isInt()) {
                result.add(item.intValue());
            }
        }
        return result;
    }

    /**
     * Returns elements of an array at the JSON pointer.
     *
     * @param pointer JSON pointer
     * @return elements; empty when missing or not an array
     */
    public List<JsonNode> elements(final String pointer) {
        final JsonNode node = root.at(pointer);
        return node.isArray() ? node.valueStream().toList() : List.of();
    }

    /**
     * Returns numbers of the data groups read from the chip ({@code nfcSession.data[].datagroup}).
     *
     * @return data group numbers, unknown names are skipped
     */
    public Set<Integer> readDatagroups() {
        final Set<Integer> result = new LinkedHashSet<>();
        for (final JsonNode item : elements("/nfcSession/data")) {
            final JsonNode name = item.path("datagroup");
            if (name.isString() && name.asString().startsWith(DATAGROUP_PREFIX)) {
                try {
                    result.add(Integer.parseInt(name.asString().substring(DATAGROUP_PREFIX.length())));
                } catch (NumberFormatException e) {
                    // unknown data group name is skipped by design
                }
            }
        }
        return result;
    }

    /**
     * Evaluates hash results: a data group matches when it has at least one entry and every entry has
     * non-null computed and stored hashes of equal decoded bytes.
     *
     * @return data group number to match flag
     */
    public Map<Integer, Boolean> hashMatches() {
        final Map<Integer, Boolean> result = new LinkedHashMap<>();
        for (final JsonNode item : elements("/nfcSession/verificationStatus/hashResults")) {
            final JsonNode group = item.path("dataGroup");
            if (group.isIntegralNumber() && group.canConvertToInt()) {
                result.merge(group.intValue(), hashEquals(item), Boolean::logicalAnd);
            }
        }
        return result;
    }

    /**
     * Checks that the data group was read from the chip and its hash is verified.
     *
     * @param datagroup data group number
     * @return {@code true} when read and hash matches
     */
    public boolean isCovered(final int datagroup) {
        return readDatagroups().contains(datagroup) && Boolean.TRUE.equals(hashMatches().get(datagroup));
    }

    @Override
    public String toString() {
        return "ReadIdSessionView{sessionId=" + sessionId() + "}";
    }

    private static boolean hashEquals(final JsonNode item) {
        final JsonNode computed = item.path("computedHash");
        final JsonNode stored = item.path("storedHash");
        if (!computed.isString() || !stored.isString()) {
            return false;
        }
        try {
            final byte[] computedBytes = Base64.getDecoder().decode(computed.asString());
            return computedBytes.length > 0 && Arrays.equals(computedBytes, Base64.getDecoder().decode(stored.asString()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
