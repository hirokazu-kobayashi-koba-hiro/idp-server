/*
 * Copyright 2025 Hirokazu Kobayashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.idp.server.account_linking;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How many links and parked sessions a tenant's cleanup removed, how many it fully revoked, and how
 * many it left (always 0 when it removes everything).
 */
public record TenantLinkedAccountCleanupResult(
    int accounts,
    int revokedAccounts,
    int parkedSessions,
    int revokedParkedSessions,
    long remaining) {

  public Map<String, Object> toMap() {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("unlinked", accounts);
    map.put("revoked", revokedAccounts);
    map.put("parked_sessions", parkedSessions);
    map.put("revoked_parked_sessions", revokedParkedSessions);
    map.put("remaining", remaining);
    return map;
  }
}
