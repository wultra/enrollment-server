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
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;

/**
 * Helpers for loading and mutating ReadID session fixtures.
 *
 * @author Roman Strobl, roman.strobl@wultra.com
 */
final class ReadIdTestSessions {

    static final ObjectMapper MAPPER = new ObjectMapper();

    private ReadIdTestSessions() {
    }

    static ObjectNode load(final String name) {
        try (InputStream in = ReadIdTestSessions.class.getResourceAsStream("/readid/" + name)) {
            return (ObjectNode) MAPPER.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static ObjectNode ok() {
        return load("session-ok.json");
    }

    static void set(final ObjectNode root, final String pointer, final Object value) {
        final int slash = pointer.lastIndexOf('/');
        final JsonNode parent = slash == 0 ? root : root.at(pointer.substring(0, slash));
        ((ObjectNode) parent).set(pointer.substring(slash + 1), MAPPER.valueToTree(value));
    }

    static void remove(final ObjectNode root, final String pointer) {
        final int slash = pointer.lastIndexOf('/');
        final JsonNode parent = slash == 0 ? root : root.at(pointer.substring(0, slash));
        ((ObjectNode) parent).remove(pointer.substring(slash + 1));
    }
}
